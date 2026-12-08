(ns uniform.compiler-probe
  "Current-source development observation for the existing Seedless controller.

  Executes the ordinary authenticated typed frontend on the complete six-owner
  cohort already selected by the SH07 plan. This is a prerequisite of the staged
  Linux LLVM candidate, not a native build, migration admission or release verifier."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str])
  (:import [java.io OutputStream]
           [java.nio.file Files StandardCopyOption]
           [java.security DigestInputStream MessageDigest]))

(def command ["clojure" "-J-Xmx2g" "-M:compiler-probe"])
(def catalog-path "bootstrap/clojure/fixtures/self-hosting/sh-25/component_build_engine.uform")
(def reader-path "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
(def syntax-path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
(def emitter-path "bootstrap/uniform/p15_s23/emitter.uform")
(def c7-source-path "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")
(def effects-source-path "language/compiler/src/uniform/effects.uform")
(def c8-source-path "language/compiler/src/uniform/compiler/c8_effect_checker_engine.uform")
(def c9-source-path "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform")
(def c10-source-path "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform")
(def c11-source-path "language/compiler/src/uniform/compiler/c11_mir_specification.uform")
(def c13-source-path "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform")
(def b3-source-path "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform")
(def b3-native-source-path "language/compiler/src/uniform/backend/b3_native_codegen.uform")
(def b13-source-path "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform")
(def meta-legality-source-path "bootstrap/uniform/src/uniform/self_hosting/meta_compiler_legality.uform")
(def through-order
  [:types :effects :ownership :safety :mir :opt-mir :llvm :elf :meta :archive])
(def ^:private cohort-dependencies
  {:authenticated-envelope []
   :bootstrap-reader [:authenticated-envelope]
   :bootstrap-syntax [:authenticated-envelope :bootstrap-reader]
   :bootstrap-macro [:authenticated-envelope :bootstrap-reader :bootstrap-syntax]
   :bootstrap-resolution [:authenticated-envelope :bootstrap-reader :bootstrap-syntax :bootstrap-macro]
   :checked-core [:authenticated-envelope :bootstrap-reader :bootstrap-syntax :bootstrap-macro :bootstrap-resolution]})
(def cohort
  ;; docs/self-hosting-sh07-completion-plan.md, candidate-scope decision.
  ;; SH25 is the existing inventory; optional target entries are not a Linux
  ;; build dependency merely because they appear in that inventory.
  [:authenticated-envelope :bootstrap-reader :bootstrap-syntax
   :bootstrap-macro :bootstrap-resolution :checked-core])

(defn- digest-hex [bytes]
  (apply str (map #(format "%02x" (bit-and 255 %)) bytes)))

(defn sha256 [bytes]
  (digest-hex (.digest (MessageDigest/getInstance "SHA-256") bytes)))

(defn- file-sha256 [file]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (with-open [input (DigestInputStream. (io/input-stream file) digest)
                output (OutputStream/nullOutputStream)]
      (.transferTo input output))
    (digest-hex (.digest digest))))

(defn digest [value]
  (sha256 (.getBytes (pr-str value) "UTF-8")))

(defn- hash-input [root path excluded-file]
  (let [root-path (.toPath (.getCanonicalFile (io/file root)))
        file (io/file root path)
        canonical (.toPath (.getCanonicalFile file))]
    (when (or (not (.startsWith canonical root-path))
              (Files/isSymbolicLink (.toPath file)))
      (throw (ex-info "Probe input escapes its source root" {:path path})))
    (if (.isDirectory file)
      (let [entries (rest (file-seq file))]
        (doseq [entry entries]
          (when (Files/isSymbolicLink (.toPath entry))
            (throw (ex-info "Probe input contains a symbolic link" {:path (str entry)}))))
        (digest (->> entries
                     (filter #(.isFile %))
                     (remove #(= excluded-file %))
                     (map (fn [entry]
                            [(str/replace (str (.relativize canonical (.toPath (.getCanonicalFile entry)))) "\\" "/")
                             (file-sha256 entry)]))
                     (sort-by first)
                     vec)))
      (file-sha256 file))))

(defn input-sha256
  "Hash actual bytes, including every descendant of a declared directory.
  Directory identities are ordered [relative-path byte-hash] rows."
  [root path]
  (hash-input root path nil))

(def input-paths
  ;; Live planning and ownership context. These bytes remain current for
  ;; admission, but do not invalidate an already executed frontend result.
  ["deps.edn" "AGENTS.md" "bootstrap/clojure/src" "bootstrap/uniform"
   "language/compiler/src" "language/runtime/src" catalog-path
   "bootstrap/clojure/fixtures/self-hosting/sh-19/minimal_runtime_engine.uform"
   "contracts"
   "docs/self-hosting-milestone-completion-plan.md"
   "docs/self-hosting-sh07-completion-plan.md"
   "docs/self-hosting-current-migration-cohort.md"
   "bootstrap/clojure/test/uniform/self_hosting/sh08_function_call_kernel_support.clj"
   "tools/uniform/compiler_probe.clj"])

(def frontend-support-input-paths
  ;; Explicit Uniform compiler/support owners for the executed frontend. The
  ;; authenticated source import closure contributes the selected modules.
  ["deps.edn" "tools/uniform/compiler_probe.clj"
   catalog-path reader-path syntax-path emitter-path
   "language/compiler/src/uniform/macro.uform"
   "language/compiler/src/uniform/resolution.uform"
   "language/compiler/src/uniform/compiler/c5_name_resolution_namespace_analyzer.uform"
   "language/compiler/src/uniform/compiler/c6_core_lowering_engine.uform"
   "language/compiler/src/uniform/compiler/c6_c10_checked_core_pipeline.uform"
   c7-source-path
   effects-source-path
   c8-source-path
   c9-source-path
   c10-source-path
   c11-source-path
   c13-source-path
   b3-source-path
   b13-source-path
   meta-legality-source-path
   "language/compiler/src/uniform/checked_core.uform"
   "language/compiler/src/uniform/compiler/l2_core_language_semantics.uform"])

(def ^:private frontend-host-namespaces
  ['uniform.bootstrap 'uniform.self-hosting.sh08-function-call-kernel-support])

(def ^:private frontend-host-source-roots
  ["bootstrap/clojure/src" "bootstrap/clojure/test" "tools"])

(def ^:private bootstrap-load-manifest
  "bootstrap/clojure/src/uniform/bootstrap_impl/load_order.edn")

(def ^:private bootstrap-loader-source
  "bootstrap/clojure/src/uniform/bootstrap_impl/loader.clj")

(defn- namespace-source-path [root namespace]
  (let [relative (-> (str namespace)
                     (str/replace "." "/")
                     (str/replace "-" "_"))]
    (some (fn [source-root]
            (some (fn [extension]
                    (let [path (str source-root "/" relative extension)]
                      (when (.isFile (io/file root path)) path)))
                  [".clj" ".cljc"]))
          frontend-host-source-roots)))

(defn- bootstrap-component-paths [root]
  (let [manifest (io/file root bootstrap-load-manifest)]
    (if (.isFile manifest)
      (let [resources (mapv #(str "bootstrap/clojure/src/" (:resource %))
                            (edn/read-string {:readers {}} (slurp manifest :encoding "UTF-8")))
            paths (into [bootstrap-load-manifest bootstrap-loader-source] resources)
            missing (remove #(.isFile (io/file root %)) paths)]
        (when (seq missing)
          (throw (ex-info "Bootstrap load manifest names missing source resources"
                          {:paths (vec missing)})))
        paths)
      [])))

(defn- top-level-source-forms [root path]
  (try
    (with-open [reader (java.io.PushbackReader.
                        (io/reader (io/file root path) :encoding "UTF-8"))]
      (binding [*read-eval* false]
        (let [eof (Object.)
              options {:read-cond :allow :features #{:clj} :readers {}}]
          (loop [forms []]
            (let [form (read (assoc options :eof eof) reader)]
              (if (identical? eof form)
                forms
                (recur (conj forms form))))))))
    (catch Exception exception
      (throw (ex-info "Frontend host dependencies cannot be read"
                      {:source-path path} exception)))))

(defn- source-dependencies [root path]
  (let [forms (top-level-source-forms root path)
        namespace-form (first forms)
        namespace-requirements (when (and (seq? namespace-form)
                                          (= 'ns (first namespace-form)))
                                 (->> (drop 2 namespace-form)
                                      (filter #(and (seq? %) (= :require (first %))))
                                      (mapcat rest)
                                      (map #(if (vector? %) (first %) %))
                                      (filter symbol?)))
        top-level-forms (if namespace-requirements (rest forms) forms)
        top-level-requirements (->> top-level-forms
                                    (filter #(and (seq? %) (symbol? (first %))
                                                  (#{"require" "clojure.core/require"}
                                                   (str (first %)))))
                                    (mapcat rest)
                                    (map (fn [argument]
                                           (if (and (seq? argument)
                                                    (= 'quote (first argument)))
                                             (second argument) argument)))
                                    (map #(if (vector? %) (first %) %))
                                    (filter symbol?))
        load-forms (filter #(and (seq? %) (symbol? (first %))
                                 (#{"load" "clojure.core/load"} (str (first %))))
                           top-level-forms)
        load-resources (mapcat (fn [form]
                                 (let [resources (rest form)]
                                   (when-not (and (seq resources) (every? string? resources))
                                     (throw (ex-info "Frontend host load resource is not a static string"
                                                     {:source-path path :form form})))
                                   resources))
                               load-forms)]
    {:namespaces (vec (concat namespace-requirements top-level-requirements))
     :loads (vec load-resources)}))

(defn- resource-path-candidates [resource]
  (let [classpath-resource? (str/starts-with? resource "/")
        relative (if classpath-resource? (subs resource 1) resource)
        normalized (.normalize (java.nio.file.Paths/get relative (make-array String 0)))
        normalized (str normalized)]
    (when (or (str/blank? relative)
              (.isAbsolute (java.nio.file.Paths/get normalized (make-array String 0)))
              (and classpath-resource?
                   (or (= ".." normalized)
                       (str/starts-with? normalized (str ".." java.io.File/separator)))))
      (throw (ex-info "Frontend host load resource escapes its source root"
                      {:resource resource})))
    (let [with-extension (if (re-find #"\.(clj|cljc)$" normalized)
                           [normalized]
                           [(str normalized ".clj") (str normalized ".cljc")])]
      (if classpath-resource?
        (mapv vector (repeat nil) with-extension)
        (vec (concat (map #(vector :owner %) with-extension)
                    (map #(vector nil %) with-extension)))))))

(defn- resolve-load-resource-path [root owner-path resource]
  (some (fn [[owner-relative? candidate]]
          (some (fn [source-root]
                  (let [absolute-root (.normalize (.toAbsolutePath
                                                   (.toPath (io/file root))))
                        root-path (.normalize (.resolve absolute-root source-root))
                        base (if owner-relative?
                               (.getParent
                                (.normalize (.resolve absolute-root owner-path)))
                               root-path)
                        resolved (.normalize (.resolve base candidate))]
                    (when (and (.startsWith resolved root-path)
                               (.isFile (.toFile resolved)))
                      (str (.relativize absolute-root resolved)))))
                frontend-host-source-roots))
        (resource-path-candidates resource)))

(defn- resolve-load-paths [root path resources]
  (mapv (fn [resource]
          (or (resolve-load-resource-path root path resource)
              (throw (ex-info "Frontend host load resource has no source path"
                              {:source-path path :resource resource}))))
        resources))

(defn frontend-host-input-paths
  "Exact source files loaded by the probe's Clojure namespace and bootstrap
  component loaders, including statically named load resources. Individual
  files avoid hashing unrelated siblings."
  [root]
  (let [components (bootstrap-component-paths root)
        manifest-resources (filter #(.endsWith ^String % ".clj") components)]
    (loop [pending-namespaces (vec frontend-host-namespaces)
           pending-paths (vec manifest-resources)
           seen-namespaces #{}
           seen-paths #{}
           source-paths []]
      (cond
        (seq pending-namespaces)
        (let [namespace (first pending-namespaces)]
          (if (contains? seen-namespaces namespace)
            (recur (subvec pending-namespaces 1) pending-paths seen-namespaces
                   seen-paths source-paths)
            (let [path (namespace-source-path root namespace)]
              (when (and (nil? path) (str/starts-with? (str namespace) "uniform."))
                (throw (ex-info "Frontend Uniform namespace has no source path"
                                {:namespace namespace})))
              (recur (subvec pending-namespaces 1)
                     (cond-> pending-paths path (conj path))
                     (conj seen-namespaces namespace)
                     seen-paths
                     source-paths))))

        (seq pending-paths)
        (let [path (first pending-paths)]
          (if (contains? seen-paths path)
            (recur pending-namespaces (subvec pending-paths 1) seen-namespaces
                   seen-paths source-paths)
            (let [{:keys [namespaces loads]} (source-dependencies root path)
                  load-paths (resolve-load-paths root path loads)]
              (recur (into pending-namespaces namespaces)
                     (into (subvec pending-paths 1) load-paths)
                     seen-namespaces
                     (conj seen-paths path)
                     (conj source-paths path)))))

        :else
        (->> (concat source-paths components)
             distinct
             vec)))))

(defn frontend-input-paths [_root closure]
  (->> (concat frontend-support-input-paths (keep :source-path closure))
       distinct
       vec))

(defn inputs [root]
  (mapv (fn [path] {:path path :sha256 (input-sha256 root path)}) input-paths))

(defn- input-records [root paths]
  (mapv (fn [path] {:path path :sha256 (input-sha256 root path)}) paths))

(defn frontend-host-input-id [root]
  (digest {:inputs (input-records root (frontend-host-input-paths root))}))

(defn execution-inputs [root observation]
  (input-records root (frontend-input-paths root (get-in observation [:route :closure]))))

(defn- captured-execution-inputs [root closure initial-inputs source-identities]
  (let [initial-by-path (into {} (map (juxt :path identity)) initial-inputs)
        source-by-path @source-identities]
    (mapv (fn [path]
            (or (get initial-by-path path)
                (get source-by-path path)
                (throw (ex-info "Frontend source was not captured during route discovery"
                                {:path path}))))
          (frontend-input-paths root closure))))

(def ^:dynamic ^:private *frontend-source-identities* nil)
(def ^:dynamic ^:private *frontend-source-changed?* nil)

(defn- capture-frontend-source! [path bytes]
  (when *frontend-source-identities*
    (let [record {:path path :sha256 (sha256 bytes)}]
      (swap! *frontend-source-identities*
             (fn [identities]
               (if-let [previous (get identities path)]
                 (do
                   (when (not= previous record)
                     (reset! *frontend-source-changed?* true))
                   identities)
                 (assoc identities path record))))
      record)))

(defn- api [name & arguments]
  (apply (requiring-resolve (symbol "uniform.bootstrap" (str name))) arguments))

(defn- canonical [root path]
  (.getCanonicalPath (io/file root path)))

(defn- progress! [event]
  (binding [*out* *err*]
    (prn event)
    (flush)))

(defn- compile-source-plan [path text]
  (let [emitter (:emitter (api 'c-backend-stage2-plan-emitter-source-rule! path :jvm))]
    (api 'p15-s23-stage2-compiler-artifact-plan emitter path text)))

(defn- compile-current [root relative]
  (let [path (canonical root relative)]
    (compile-source-plan path (slurp path :encoding "UTF-8"))))

(defn- current-emitter [root]
  ;; The existing development owner checks the current source snapshot, ABI,
  ;; emitter rule join and recomputable plan. Historical pins stay unchanged.
  (api 'p15-s23-stage2-current-expression-development-binding!
       (canonical root emitter-path)))

(defn- catalog [root]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :seedless-current-source-observation :compiler-artifact-plan? true}
       (compile-current root catalog-path) 'sh25-authoritative-component-catalog []))

(defn- module-header [root component]
  ;; Header routing only. The actual C2/C3/SH05/SH06 route below rereads and
  ;; authenticates complete source; this host declaration is not a C5 product.
  (let [path (canonical root (:source-path component))
        bytes (Files/readAllBytes (.toPath (io/file path)))
        _ (capture-frontend-source! (:source-path component) bytes)
        records (api 'read-source-form-records path (String. bytes "UTF-8"))]
    (api 'parse-module path (mapv :form records))))

(defn- module-source-name [component]
  ;; Only locate a declared source candidate. Its actual header is checked
  ;; below, and C5 still authenticates the entire imported source product.
  (-> (:source-path component)
      (str/replace #"^(bootstrap/uniform/src/|language/compiler/src/|language/runtime/src/)" "")
      (str/replace #"\.uform$" "")
      (str/replace "/" ".")
      (str/replace "_" "-")
      symbol))

(defn- source-closure
  ([root inventory]
   (source-closure root inventory cohort))
  ([root inventory selected-ids]
   ;; SH25's historical catalog omits the real Effects import that the existing
   ;; C8 module route already requires. Preserve every root and that existing
   ;; implementation dependency; stage-order edges are not namespace imports.
   (let [effects {:component-id :effects-implementation :category :analyzer
                  :source-path "language/compiler/src/uniform/effects.uform"
                  :dependencies []}
         components (conj inventory effects)
         by-id (into {} (map (juxt :component-id identity)) components)
         target-ids (if (seq selected-ids) (vec (distinct selected-ids)) cohort)
         roots (mapv (fn [id]
                       (or (get by-id id)
                           (throw (ex-info "Selected frontend owner is absent from the existing inventory"
                                           {:id "COMPILER-PROBE-DEPENDENCY" :component id
                                            :reason :missing-cohort-source}))))
                     target-ids)
         by-module (into {} (map (juxt module-source-name identity)) components)
         ordered (atom [])
         visited (atom #{})]
     (letfn [(visit! [component ancestors required-module]
               (let [id (:component-id component)
                     header (module-header root component)]
                 (when (and required-module (not= required-module (:module header)))
                   (throw (ex-info "Declared import source has a different namespace"
                                   {:id "COMPILER-PROBE-DEPENDENCY" :component id
                                    :reason :import-source-namespace :expected required-module
                                    :actual (:module header)})))
                 (when (contains? ancestors id)
                   (throw (ex-info "Declared compiler imports contain a cycle"
                                   {:id "COMPILER-PROBE-DEPENDENCY" :component id :reason :import-cycle})))
                 (when-not (contains? @visited id)
                   (doseq [dependency (:requires header)]
                     (if-let [producer (get by-module (:module dependency))]
                       (visit! producer (conj ancestors id) (:module dependency))
                       (throw (ex-info "Declared compiler import has no selected source"
                                       {:id "COMPILER-PROBE-DEPENDENCY" :component id
                                        :reason :missing-import-source :dependency dependency}))))
                   (swap! visited conj id)
                   (swap! ordered conj (assoc component
                                              :source-module (:module header)
                                              :source-imports (mapv :module (:requires header)))))))]
       (doseq [component roots] (visit! component #{} nil))
       @ordered))))

(defn module-inputs [component resolved]
  {:artifact :uniform/sh06-module-inputs :schema-version 1
   :module-artifacts
   (mapv (fn [module]
           (or (get resolved module)
               (throw (ex-info "Required compiler module has no accepted C5 product"
                               {:id "COMPILER-PROBE-DEPENDENCY" :reason :missing-module-product
                                :module module :component (:component-id component)}))))
         (:source-imports component))})

(def ^:private through-stage-index
  (into {} (map-indexed (fn [idx stage] [stage idx])) through-order))

(defn- through-includes? [through target]
  (let [t (or through :types)]
    (if (contains? #{:native-elf :native-archive} t)
      (or (= target :native-elf)
          (and (= target :native-archive) (= t :native-archive))
          (contains? #{:types :effects :ownership :safety :mir :opt-mir} target))
      (>= (get through-stage-index t 0)
          (get through-stage-index target 0)))))

(defn route
  ([closure]
   (route closure cohort))
  ([closure selected-ids]
   (route closure selected-ids nil))
  ([closure selected-ids cache-dir]
   (route closure selected-ids cache-dir :types))
  ([closure selected-ids cache-dir through]
   (route closure selected-ids cache-dir through nil))
  ([closure selected-ids cache-dir through emit-dir]
   (let [through (or through :types)
         target-ids (if (seq selected-ids) (vec (distinct selected-ids)) cohort)
         full-cohort? (= target-ids (vec cohort))
         scope (cond
                 (some? cache-dir) :development-cached-observation
                 full-cohort? :complete-six-owner-typed-frontend-prerequisite
                 :else :targeted-component-subset)
         stage-label (case through
                       :effects :current-source-body-effects
                       :ownership :current-source-ownership
                       :safety :current-source-safety
                       :mir :current-source-mir
                       :opt-mir :current-source-opt-mir
                       :llvm :current-source-llvm
                       :elf :current-source-elf-b13
                       :meta :current-source-meta-legality
                       :archive :current-source-elf-archive
                       :native-elf :current-source-native-datum-elf
                       :native-archive :current-source-native-datum-archive
                       :current-source-function-types)
         remaining-boundary (case through
                              :effects :ownership-safety-mir-native-runtime-library-build-rebuild-release
                              :ownership :safety-mir-native-runtime-library-build-rebuild-release
                              :safety :mir-native-runtime-library-build-rebuild-release
                              :mir :native-runtime-library-build-rebuild-release
                              :opt-mir :llvm-native-runtime-library-build-rebuild-release
                              :llvm :runtime-library-build-rebuild-release
                              :elf :native-runtime-linking-rebuild-release
                              :meta :native-runtime-archive-linking-rebuild-release
                              :archive :full-runtime-impl-linux-elf-linking-rebuild-release
                              :native-elf :native-datum-elf-linking-rebuild-release
                              :native-archive :full-native-datum-linux-executable-linking-rebuild-release
                              :effects-ownership-safety-mir-native-runtime-library-build-rebuild-release)]
     (cond-> {:command command
              :stage stage-label
              :through through
              :target :llvm-x86_64-linux
              :triple "x86_64-unknown-linux-gnu"
              :abi :sysv-amd64
              :toolchain "LLVM 20.1.8"
              :execution-host {:clojure (clojure-version)
                               :java (System/getProperty "java.version")
                               :jvm-arguments (vec (.getInputArguments
                                                    (java.lang.management.ManagementFactory/getRuntimeMXBean)))
                               :max-heap-bytes (.maxMemory (Runtime/getRuntime))
                               :os (System/getProperty "os.name")
                               :architecture (System/getProperty "os.arch")}
              :frontend-profile :meta
              :frontend-target :jvm
              :catalog catalog-path
              :closure closure
              :scope scope
              :closure-basis "docs/self-hosting-sh07-completion-plan.md: candidate-scope decision"
              :remaining-boundary remaining-boundary
              :build-graph-status :actual-native-compiler-build-recipe-unresolved}
       (not full-cohort?)
       (assoc :selected-components target-ids)
       (some? cache-dir)
       (assoc :cache-dir (str cache-dir))
       (some? emit-dir)
       (assoc :emit-dir (str emit-dir))))))

(defn- stage-cache-context-id [root frontend-host-id]
  (let [support-paths (remove #{c7-source-path effects-source-path c8-source-path c9-source-path c10-source-path c11-source-path c13-source-path b3-source-path b3-native-source-path b13-source-path}
                              frontend-support-input-paths)]
    (digest {:schema 1
             :frontend-host-input-id frontend-host-id
             :support-inputs (mapv (fn [path]
                                     {:path path
                                      :sha256 (input-sha256 root path)})
                                   support-paths)})))

(defn- stage-cache-key [context-id component stage source-sha256 upstream]
  (digest {:schema 1
           :stage stage
           :context-id context-id
           :component-id (:component-id component)
           :source-path (:source-path component)
           :source-sha256 source-sha256
           :upstream upstream}))

(defn- stage-cache-file [cache-dir component stage cache-key]
  (io/file (str cache-dir)
           (str (name (:component-id component)) "-" (name stage) "-" cache-key ".edn")))

(defn- read-stage-cache [cache-dir component stage cache-key]
  (when cache-dir
    (let [file (stage-cache-file cache-dir component stage cache-key)]
      (when (.isFile file)
        (try
          (let [entry (with-open [reader (java.io.PushbackReader.
                                          (java.io.BufferedReader.
                                           (io/reader file :encoding "UTF-8")
                                           65536))]
                        (binding [*read-eval* false]
                          (read {:eof nil} reader)))]
            (when (and (map? entry)
                       (= cache-key (:cache-key entry))
                       (= stage (:stage entry))
                       (contains? entry :value))
              (:value entry)))
          (catch Exception _ nil))))))

(defn- write-stage-cache! [cache-dir component stage cache-key value]
  (when cache-dir
    (let [dir (io/file (str cache-dir))]
      (try
        (.mkdirs dir)
        (let [target (stage-cache-file dir component stage cache-key)
              temp (java.io.File/createTempFile "probe-stage-" ".tmp" dir)
              tail (volatile! "")
              check-chunk! (fn [^String chunk]
                             (let [window (str @tail chunk)]
                               (when (or (>= (.indexOf window "#object[") 0)
                                         (>= (.indexOf window "#'") 0))
                                 (throw (ex-info "Stage cache entry is not readable"
                                                 {:id ::unprintable-stage-cache})))
                               (vreset! tail
                                        (if (> (count window) 7)
                                          (subs window (- (count window) 7))
                                          window))))]
          (try
            (with-open [delegate (java.io.BufferedWriter.
                                  (java.io.OutputStreamWriter.
                                   (java.io.FileOutputStream. temp)
                                   java.nio.charset.StandardCharsets/UTF_8)
                                  65536)
                        guarding-writer
                        (proxy [java.io.Writer] []
                          (write
                            ([x]
                             (cond
                               (integer? x) (let [s (str (char (int x)))]
                                              (check-chunk! s)
                                              (.write delegate (int x)))
                               (string? x) (do (check-chunk! ^String x)
                                               (.write delegate ^String x))
                               :else (let [^chars cs x
                                           s (String. cs)]
                                       (check-chunk! s)
                                       (.write delegate cs))))
                            ([x off len]
                             (let [off (int off)
                                   len (int len)]
                               (when (pos? len)
                                 (if (string? x)
                                   (let [s (subs ^String x off (+ off len))]
                                     (check-chunk! s)
                                     (.write delegate s))
                                   (let [^chars cs x
                                         s (String. cs off len)]
                                     (check-chunk! s)
                                     (.write delegate cs off len)))))))
                          (flush [] (.flush delegate))
                          (close [] (.close delegate)))
                        buffered-out (java.io.BufferedWriter. guarding-writer 65536)]
              (binding [*out* buffered-out
                        *print-length* nil
                        *print-level* nil
                        *print-dup* false
                        *print-meta* true
                        *print-readably* true]
                (pr {:cache-key cache-key :stage stage :value value})
                (.flush buffered-out)))
            (Files/move (.toPath temp) (.toPath target)
                        (into-array java.nio.file.CopyOption
                                    [StandardCopyOption/REPLACE_EXISTING
                                     StandardCopyOption/ATOMIC_MOVE]))
            (catch Exception _
              (.delete temp))
            (finally
              (when (.exists temp) (.delete temp)))))
        (catch Exception _ nil))))
  value)

(defn- type-api [function & arguments]
  (apply (requiring-resolve
          (symbol "uniform.self-hosting.sh08-function-call-kernel-support" (str function)))
         arguments))

(defn- type-request [component core report requests]
  ;; The existing B47 constructor retains the actual wrapper, independently
  ;; replayed SH07 report and digest binding. No supplied type facts or fixture
  ;; Core replaces the complete source product.
  (let [coordinator (type-api 'coordinator-verification core report)
        context (type-api 'b47-context core report coordinator)]
    (cond-> {:canonical-core-artifact (:canonical-core-artifact context)
             :b47-context context
             :coordinator-verification coordinator}
      (seq (:source-imports component))
      (assoc :module-type-inputs
             {:artifact :uniform/sh08-module-type-inputs :schema-version 1
              :module-requests
              (mapv (fn [module]
                      (or (get requests module)
                          (throw (ex-info "Imported compiler source has no verified C7 request"
                                          {:id "COMPILER-PROBE-DEPENDENCY"
                                           :reason :missing-module-type-product :module module}))))
                    (:source-imports component))}))))

(defn- require-compiler-result! [result expected boundary]
  (when-not (= expected (:status result))
    (let [diagnostic (first (:diagnostics result))]
      (throw (ex-info (str boundary " did not accept the complete compiler module")
                      (merge diagnostic
                             {:id (or (:rule diagnostic) (:id diagnostic) "COMPILER-PROBE-REJECTION")
                              :compiler-result-status (:status result)
                              :diagnostic diagnostic}))))))

(defn- run-function-types! [invoke request enter-stage!]
  (let [t0 (System/nanoTime)]
    (enter-stage! :function-types)
    (let [typed (invoke 'sh08-function-type-core-artifact [request])]
      (progress! {:stage :function-types
                  :status (:status typed)
                  :elapsed-ms (quot (- (System/nanoTime) t0) 1000000)})
      (require-compiler-result! typed :accepted "Current C7")
      (let [t1 (System/nanoTime)]
        (enter-stage! :type-verification)
        (let [verification (invoke 'sh08-verify-function-type-result [request typed])]
          (progress! {:stage :type-verification
                      :status (:status verification)
                      :elapsed-ms (quot (- (System/nanoTime) t1) 1000000)})
          (require-compiler-result! verification :passed "Current C7 verification")
          {:typed typed :verification verification})))))

(defn- load-or-compile-effects-plan [root cache-dir cache-context-id effects-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :effects-implementation
                                                      :source-path effects-source-path}
                                    :effects-plan effects-sha nil))
        cached (read-stage-cache cache-dir {:component-id :effects-implementation} :effects-plan plan-key)]
    (if cached
      (do
        (progress! {:component :effects-implementation :stage :effects-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :effects-implementation :stage :effects-plan :status :started})
            path (canonical root effects-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :effects-implementation :stage :effects-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :effects-implementation} :effects-plan plan-key plan))
        plan))))

(defn- invoke-effects-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh09-body-effect-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-body-effects! [effects-plan component request typed verification enter-stage!]
  (let [seal-t0 (System/nanoTime)
        binding (type-api 'seal-binding request typed verification)
        _ (progress! {:component (:component-id component) :stage :effect-binding :status :ready
                      :elapsed-ms (quot (- (System/nanoTime) seal-t0) 1000000)})
        build-t0 (System/nanoTime)
        _ (enter-stage! :body-effects)
        effected (invoke-effects-plan effects-plan 'build-body-effect-result
                                      [typed verification binding])
        _ (progress! {:component (:component-id component) :stage :body-effects
                      :status (:status effected)
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! effected :accepted "Current C8")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :effect-verification)
        effect-ver (invoke-effects-plan effects-plan 'verify-body-effect-result
                                        [typed verification binding effected])
        _ (progress! {:component (:component-id component) :stage :effect-verification
                      :status (:status effect-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! effect-ver :passed "Current C8 verification")]
    {:effected effected :verification effect-ver :binding binding}))

(defn- load-or-compile-ownership-plan [root cache-dir cache-context-id c9-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :ownership-implementation
                                                      :source-path c9-source-path}
                                    :ownership-plan c9-sha nil))
        cached (read-stage-cache cache-dir {:component-id :ownership-implementation} :ownership-plan plan-key)]
    (if cached
      (do
        (progress! {:component :ownership-implementation :stage :ownership-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :ownership-implementation :stage :ownership-plan :status :started})
            path (canonical root c9-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :ownership-implementation :stage :ownership-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :ownership-implementation} :ownership-plan plan-key plan))
        plan))))

(defn- invoke-ownership-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh10-module-ownership-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-ownership! [ownership-plan component effected verification enter-stage!]
  (let [build-t0 (System/nanoTime)
        _ (enter-stage! :ownership-analysis)
        owned (invoke-ownership-plan ownership-plan 'sh10-build-module-ownership-result
                                     [effected verification])
        _ (progress! {:component (:component-id component) :stage :ownership-analysis
                      :status (:status owned)
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! owned :accepted "Current C9")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :ownership-verification)
        ownership-ver (invoke-ownership-plan ownership-plan 'sh10-verify-module-ownership-result
                                             [effected verification owned])
        _ (progress! {:component (:component-id component) :stage :ownership-verification
                      :status (:status ownership-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! ownership-ver :passed "Current C9 verification")]
    {:owned owned :verification ownership-ver}))

(defn- load-or-compile-safety-plan [root cache-dir cache-context-id c10-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :safety-implementation
                                                      :source-path c10-source-path}
                                    :safety-plan c10-sha nil))
        cached (read-stage-cache cache-dir {:component-id :safety-implementation} :safety-plan plan-key)]
    (if cached
      (do
        (progress! {:component :safety-implementation :stage :safety-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :safety-implementation :stage :safety-plan :status :started})
            path (canonical root c10-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :safety-implementation :stage :safety-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :safety-implementation} :safety-plan plan-key plan))
        plan))))

(defn- invoke-safety-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh11-module-safety-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-safety! [safety-plan component effected effect-ver owned ownership-ver enter-stage!]
  (let [build-t0 (System/nanoTime)
        _ (enter-stage! :safety-analysis)
        safety (invoke-safety-plan safety-plan 'sh11-build-module-safety-result
                                   [effected effect-ver owned ownership-ver])
        _ (progress! {:component (:component-id component) :stage :safety-analysis
                      :status (:status safety)
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! safety :accepted "Current C10")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :safety-verification)
        safety-ver (invoke-safety-plan safety-plan 'sh11-verify-module-safety-result
                                       [effected effect-ver owned ownership-ver safety])
        _ (progress! {:component (:component-id component) :stage :safety-verification
                      :status (:status safety-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! safety-ver :passed "Current C10 verification")]
    {:safety safety :verification safety-ver}))

(defn- load-or-compile-mir-plan [root cache-dir cache-context-id c11-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :mir-implementation
                                                      :source-path c11-source-path}
                                    :mir-plan c11-sha nil))
        cached (read-stage-cache cache-dir {:component-id :mir-implementation} :mir-plan plan-key)]
    (if cached
      (do
        (progress! {:component :mir-implementation :stage :mir-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :mir-implementation :stage :mir-plan :status :started})
            path (canonical root c11-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :mir-implementation :stage :mir-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :mir-implementation} :mir-plan plan-key plan))
        plan))))

(defn- invoke-mir-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh12-module-mir-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-mir! [mir-plan component effected effect-ver owned ownership-ver safety safety-ver enter-stage!]
  (let [build-t0 (System/nanoTime)
        _ (enter-stage! :mir-construction)
        mir (invoke-mir-plan mir-plan 'sh12-build-module-mir-result
                             [effected effect-ver owned ownership-ver safety safety-ver])
        _ (progress! {:component (:component-id component) :stage :mir-construction
                      :status (:status mir)
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! mir :accepted "Current C11")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :mir-verification)
        mir-ver (invoke-mir-plan mir-plan 'sh12-verify-module-mir-result
                                 [effected effect-ver owned ownership-ver safety safety-ver mir])
        _ (progress! {:component (:component-id component) :stage :mir-verification
                      :status (:status mir-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! mir-ver :passed "Current C11 verification")]
    {:mir mir :verification mir-ver}))

(defn- load-or-compile-opt-mir-plan [root cache-dir cache-context-id c13-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :opt-mir-implementation
                                                      :source-path c13-source-path}
                                    :opt-mir-plan c13-sha nil))
        cached (read-stage-cache cache-dir {:component-id :opt-mir-implementation} :opt-mir-plan plan-key)]
    (if cached
      (do
        (progress! {:component :opt-mir-implementation :stage :opt-mir-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :opt-mir-implementation :stage :opt-mir-plan :status :started})
            path (canonical root c13-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :opt-mir-implementation :stage :opt-mir-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :opt-mir-implementation} :opt-mir-plan plan-key plan))
        plan))))

(defn- invoke-opt-mir-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh16-module-opt-mir-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-opt-mir! [opt-mir-plan component mir mir-ver enter-stage!]
  (let [build-t0 (System/nanoTime)
        _ (enter-stage! :mir-optimization)
        opt-mir (invoke-opt-mir-plan opt-mir-plan 'sh16-optimize-module-mir-result [mir mir-ver])
        _ (progress! {:component (:component-id component) :stage :mir-optimization
                      :status (:status opt-mir)
                      :eliminated-pure-ops (get-in opt-mir [:optimization-summary :eliminated-pure-instruction-count])
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! opt-mir :accepted "Current C13")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :mir-optimization-verification)
        opt-ver (invoke-opt-mir-plan opt-mir-plan 'sh16-verify-module-mir-result [mir mir-ver opt-mir])
        _ (progress! {:component (:component-id component) :stage :mir-optimization-verification
                      :status (:status opt-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! opt-ver :passed "Current C13 verification")]
    {:opt-mir opt-mir :verification opt-ver}))

(defn write-llvm-ir-lines!
  "Stream emitted B3 LLVM IR lines linearly to writer without materializing full module text."
  [llvm ^java.io.Writer writer]
  (if (and (empty? (:header-lines llvm))
           (empty? (:function-order llvm))
           (seq (:ir-lines llvm)))
    (doseq [line (:ir-lines llvm)]
      (.write writer (str line "\n")))
    (do
      (doseq [line (:header-lines llvm)]
        (.write writer (str line "\n")))
      (.write writer "\n")
      (doseq [line (:declaration-lines llvm)]
        (.write writer (str line "\n")))
      (let [fns (:functions llvm)]
        (doseq [fn-id (:function-order llvm)]
          (.write writer "\n")
          (doseq [line (or (:llvm-lines (get fns fn-id))
                           (:ir-lines (get fns fn-id)))]
            (.write writer (str line "\n"))))))))

(defn verify-llvm-ir-with-clang!
  "Verify B3 LLVM IR syntax and SSA validity using clang targeting x86_64-unknown-linux-gnu."
  [llvm]
  (let [clang (if (.canExecute (io/file "/usr/bin/clang")) "/usr/bin/clang" "clang")
        pb (ProcessBuilder. ^java.util.List
                            [clang "-x" "ir" "-target" "x86_64-unknown-linux-gnu"
                             "-O0" "-S" "-emit-llvm" "-o" "/dev/null" "-"])
        proc (.start pb)
        stderr-future (future (slurp (.getErrorStream proc) :encoding "UTF-8"))]
    (try
      (with-open [writer (java.io.BufferedWriter.
                          (java.io.OutputStreamWriter.
                           (.getOutputStream proc)
                           java.nio.charset.StandardCharsets/UTF_8)
                          65536)]
        (write-llvm-ir-lines! llvm writer)
        (.flush writer))
      (catch Exception e
        (.destroyForcibly proc)
        (throw (ex-info "Failed streaming LLVM IR to clang"
                        {:id "B3-PASS"
                         :reason :clang-llvm-ir-stream-failed
                         :stderr @stderr-future}
                        e))))
    (let [exit (.waitFor proc)
          stderr @stderr-future]
      (when-not (zero? exit)
        (throw (ex-info "Clang rejected emitted LLVM IR"
                        {:id "B3-PASS"
                         :reason :clang-llvm-ir-verification-failed
                         :exit exit
                         :stderr stderr})))
      {:status :passed :tool clang :exit exit})))

(defn- load-or-compile-llvm-plan [root cache-dir cache-context-id b3-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :llvm-implementation
                                                      :source-path b3-source-path}
                                    :llvm-plan b3-sha nil))
        cached (read-stage-cache cache-dir {:component-id :llvm-implementation} :llvm-plan plan-key)]
    (if cached
      (do
        (progress! {:component :llvm-implementation :stage :llvm-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :llvm-implementation :stage :llvm-plan :status :started})
            path (canonical root b3-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :llvm-implementation :stage :llvm-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :llvm-implementation} :llvm-plan plan-key plan))
        plan))))

(defn- invoke-llvm-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-b3-module-llvm-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-llvm! [llvm-plan component mir mir-ver enter-stage!]
  (let [build-t0 (System/nanoTime)
        _ (enter-stage! :llvm-lowering)
        llvm (invoke-llvm-plan llvm-plan 'b3-build-module-llvm-result [mir mir-ver])
        _ (progress! {:component (:component-id component) :stage :llvm-lowering
                      :status (:status llvm)
                      :elapsed-ms (quot (- (System/nanoTime) build-t0) 1000000)})
        _ (require-compiler-result! llvm :accepted "Current B3")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :llvm-verification)
        llvm-ver (invoke-llvm-plan llvm-plan 'b3-verify-module-llvm-result [mir mir-ver llvm])
        _ (progress! {:component (:component-id component) :stage :llvm-verification
                      :status (:status llvm-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! llvm-ver :passed "Current B3 verification")
        clang-t0 (System/nanoTime)
        _ (enter-stage! :llvm-ir-clang-verify)
        clang-ver (verify-llvm-ir-with-clang! llvm)
        _ (progress! {:component (:component-id component) :stage :llvm-ir-clang-verify
                      :status (:status clang-ver)
                      :elapsed-ms (quot (- (System/nanoTime) clang-t0) 1000000)})]
    {:llvm llvm :verification llvm-ver :clang-verification clang-ver}))

(defn parse-elf64-header
  "Validate and decode a little-endian ELF64 relocatable x86_64 object header."
  [^bytes bs]
  (let [n (if bs (alength bs) 0)]
    (when (< n 64)
      (throw (ex-info "ELF64 header shorter than 64 bytes"
                      {:id "B3-ABI" :reason :invalid-elf64-x86-64-object-header :byte-count n})))
    (let [b0 (bit-and 255 (int (aget bs 0)))
          b1 (bit-and 255 (int (aget bs 1)))
          b2 (bit-and 255 (int (aget bs 2)))
          b3 (bit-and 255 (int (aget bs 3)))
          ei-class (bit-and 255 (int (aget bs 4)))
          ei-data (bit-and 255 (int (aget bs 5)))
          u16 (fn [off]
                (bit-or (bit-and 255 (int (aget bs off)))
                        (bit-shift-left (bit-and 255 (int (aget bs (inc off)))) 8)))
          e-type (u16 16)
          e-machine (u16 18)]
      (when-not (and (= [0x7f (int \E) (int \L) (int \F)] [b0 b1 b2 b3])
                     (= 2 ei-class)
                     (= 1 ei-data)
                     (= 1 e-type)
                     (= 62 e-machine))
        (throw (ex-info "Object file is not ELF64 little-endian relocatable x86_64"
                        {:id "B3-ABI"
                         :reason :invalid-elf64-x86-64-object-header
                         :magic [b0 b1 b2 b3]
                         :ei-class ei-class
                         :ei-data ei-data
                         :e-type e-type
                         :e-machine e-machine})))
      {:elf-class :elf64
       :elf-endianness :little
       :elf-type :relocatable
       :elf-machine :x86_64
       :byte-count n})))

(defn emit-and-verify-elf64-object!
  "Compile verified B3 LLVM IR to an x86_64 ELF64 relocatable object (.o) via clang,
  verify its ELF64 header, and return a :uniform/sh18-elf64-x86-64-object-record."
  [llvm & [{:keys [obj-file ir-file]}]]
  (let [clang (if (.canExecute (io/file "/usr/bin/clang")) "/usr/bin/clang" "clang")
        temp-obj? (nil? obj-file)
        target-obj (if temp-obj?
                     (.toFile (Files/createTempFile "uniform-b3-" ".o"
                                                    (make-array java.nio.file.attribute.FileAttribute 0)))
                     (let [f (io/file obj-file)]
                       (when-let [p (.getParentFile f)]
                         (.mkdirs p))
                       f))
        _ (when ir-file
            (when-let [p (.getParentFile (io/file ir-file))]
              (.mkdirs p)))
        pb (ProcessBuilder. ^java.util.List
                            [clang "-x" "ir" "-target" "x86_64-unknown-linux-gnu"
                             "-O0" "-c" "-o" (.getAbsolutePath target-obj) "-"])
        proc (.start pb)
        stderr-future (future (slurp (.getErrorStream proc) :encoding "UTF-8"))
        md (MessageDigest/getInstance "SHA-256")
        byte-count (long-array 1)]
    (try
      (try
        (let [^java.io.OutputStream ir-out (when ir-file (java.io.FileOutputStream. (io/file ir-file)))
              proc-out (.getOutputStream proc)
              tee-out (proxy [java.io.OutputStream] []
                        (write
                          ([x]
                           (let [b (int x)]
                             (aset byte-count 0 (inc (aget byte-count 0)))
                             (.update md (unchecked-byte b))
                             (.write proc-out b)
                             (when ir-out (.write ir-out b))))
                          ([^bytes bs off len]
                           (let [off (int off)
                                 len (int len)]
                             (when (pos? len)
                               (aset byte-count 0 (+ (aget byte-count 0) (long len)))
                               (.update md bs off len)
                               (.write proc-out bs off len)
                               (when ir-out (.write ir-out bs off len))))))
                        (flush []
                          (.flush proc-out)
                          (when ir-out (.flush ir-out)))
                        (close []
                          (try (.close proc-out)
                               (finally
                                 (when ir-out (.close ir-out))))))]
          (with-open [writer (java.io.BufferedWriter.
                              (java.io.OutputStreamWriter.
                               tee-out
                               java.nio.charset.StandardCharsets/UTF_8)
                              65536)]
            (write-llvm-ir-lines! llvm writer)
            (.flush writer)))
        (catch Exception e
          (.destroyForcibly proc)
          (throw (ex-info "Failed streaming LLVM IR for ELF64 emission"
                          {:id "B3-PASS"
                           :reason :clang-elf-stream-failed
                           :stderr @stderr-future}
                          e))))
      (let [exit (.waitFor proc)
            stderr @stderr-future]
        (when-not (zero? exit)
          (throw (ex-info "Clang rejected LLVM IR during ELF64 emission"
                          {:id "B3-PASS"
                           :reason :clang-elf-emission-failed
                           :exit exit
                           :stderr stderr})))
        (let [obj-bytes (Files/readAllBytes (.toPath target-obj))
              hdr (parse-elf64-header obj-bytes)]
          {:artifact :uniform/sh18-elf64-x86-64-object-record
           :schema-version 1
           :status :emitted
           :target :llvm-x86_64-linux
           :target-triple "x86_64-unknown-linux-gnu"
           :abi :sysv-amd64
           :object-format :elf
           :elf-class (:elf-class hdr)
           :elf-endianness (:elf-endianness hdr)
           :elf-type (:elf-type hdr)
           :elf-machine (:elf-machine hdr)
           :ir-sha256 (str "sha256:" (digest-hex (.digest md)))
           :ir-byte-count (aget byte-count 0)
           :object-sha256 (str "sha256:" (sha256 obj-bytes))
           :object-byte-count (:byte-count hdr)
           :tool clang
           :tool-exit exit
           :release-attempt? false}))
      (finally
        (when (and temp-obj? (.exists target-obj))
          (.delete target-obj))))))

(defn compile-and-run-host-native-llvm!
  "Link emitted Uniform LLVM IR modules plus a native caller driver via host clang
  (-x ir -O0 -Wno-override-module) and execute the resulting native binary directly
  with zero Clojure/JVM runtime. Explicitly tagged :host-native-execution-harness
  and never claimed as x86_64-unknown-linux-gnu release execution."
  [{:keys [ir-modules driver-ir-lines work-dir binary-name args]
    :or {binary-name "uniform-native-bin" args []}}]
  (let [clang (if (.canExecute (io/file "/usr/bin/clang")) "/usr/bin/clang" "clang")
        temp-dir? (nil? work-dir)
        out-dir (if temp-dir?
                  (.toFile (Files/createTempDirectory
                            "uniform-host-native-"
                            (make-array java.nio.file.attribute.FileAttribute 0)))
                  (let [f (io/file work-dir)]
                    (.mkdirs f)
                    f))]
    (try
      (let [ll-files (vec
                      (map-indexed
                       (fn [idx m]
                         (let [ll-file (io/file out-dir (str "mod_" idx ".ll"))]
                           (with-open [w (io/writer ll-file :encoding "UTF-8")]
                             (if (map? m)
                               (write-llvm-ir-lines! m w)
                               (doseq [line m]
                                 (.write w (str line "\n")))))
                           (.getAbsolutePath ll-file)))
                       ir-modules))
            driver-ll (io/file out-dir "driver.ll")
            _ (with-open [w (io/writer driver-ll :encoding "UTF-8")]
                (doseq [line driver-ir-lines]
                  (.write w (str line "\n"))))
            all-ll (conj ll-files (.getAbsolutePath driver-ll))
            bin-file (io/file out-dir binary-name)
            link-cmd (into [clang "-x" "ir" "-O0" "-Wno-override-module"
                            "-o" (.getAbsolutePath bin-file)]
                           all-ll)
            link-res (apply shell/sh link-cmd)]
        (when-not (zero? (:exit link-res))
          (throw (ex-info "Host native clang link failed"
                          {:id "B3-NATIVE-LINK"
                           :reason :host-clang-link-failed
                           :command link-cmd
                           :exit (:exit link-res)
                           :stderr (:err link-res)
                           :stdout (:out link-res)})))
        (let [pb (ProcessBuilder. ^java.util.List
                                  (into [(.getAbsolutePath bin-file)] (map str args)))
              proc (.start pb)
              stdout-future (future (slurp (.getInputStream proc) :encoding "UTF-8"))
              stderr-future (future (slurp (.getErrorStream proc) :encoding "UTF-8"))
              exit (.waitFor proc)
              stdout @stdout-future
              stderr @stderr-future]
          {:artifact :uniform/sh18-host-native-execution-result
           :schema-version 1
           :execution-harness :host-native-execution-harness
           :linux-release-evidence? false
           :tool clang
           :binary-path (.getAbsolutePath bin-file)
           :ll-files all-ll
           :exit exit
           :stdout stdout
           :stderr stderr}))
      (finally
        (when temp-dir?
          (doseq [f (reverse (file-seq out-dir))]
            (.delete f)))))))

(defn- load-or-compile-b13-plan [root cache-dir cache-context-id b13-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :b13-implementation
                                                      :source-path b13-source-path}
                                    :b13-plan b13-sha nil))
        cached (read-stage-cache cache-dir {:component-id :b13-implementation} :b13-plan plan-key)]
    (if cached
      (do
        (progress! {:component :b13-implementation :stage :b13-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :b13-implementation :stage :b13-plan :status :started})
            path (canonical root b13-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :b13-implementation :stage :b13-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :b13-implementation} :b13-plan plan-key plan))
        plan))))

(defn- invoke-b13-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh20-b13-bundle-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-elf-and-b13! [b13-plan component llvm llvm-ver emit-dir enter-stage!]
  (let [comp-name (name (:component-id component))
        comp-dir (when emit-dir (io/file (str emit-dir) comp-name))
        ir-file (when comp-dir (io/file comp-dir (str comp-name ".ll")))
        obj-file (when comp-dir (io/file comp-dir (str comp-name ".o")))
        elf-t0 (System/nanoTime)
        _ (enter-stage! :elf-emission)
        elf-record (emit-and-verify-elf64-object! llvm {:obj-file obj-file :ir-file ir-file})
        _ (progress! {:component (:component-id component) :stage :elf-emission
                      :status (:status elf-record)
                      :object-bytes (:object-byte-count elf-record)
                      :object-sha256 (:object-sha256 elf-record)
                      :elapsed-ms (quot (- (System/nanoTime) elf-t0) 1000000)})
        b13-t0 (System/nanoTime)
        _ (enter-stage! :b13-artifact-bundle)
        bundle (invoke-b13-plan b13-plan 'sh20-build-module-artifact-bundle [llvm llvm-ver elf-record])
        _ (progress! {:component (:component-id component) :stage :b13-artifact-bundle
                      :status (:status bundle)
                      :elapsed-ms (quot (- (System/nanoTime) b13-t0) 1000000)})
        _ (require-compiler-result! bundle :accepted "Current B13")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :b13-bundle-verification)
        bundle-ver (invoke-b13-plan b13-plan 'sh20-verify-module-artifact-bundle [llvm llvm-ver elf-record bundle])
        _ (progress! {:component (:component-id component) :stage :b13-bundle-verification
                      :status (:status bundle-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! bundle-ver :passed "Current B13 verification")]
    (when comp-dir
      (.mkdirs comp-dir)
      (spit (io/file comp-dir "manifest.edn") (pr-str (:manifest bundle)) :encoding "UTF-8")
      (spit (io/file comp-dir "b13-bundle.edn")
            (pr-str (assoc bundle :emitted-files {:llvm-ir (.getPath ir-file)
                                                  :elf64-object (.getPath obj-file)}))
            :encoding "UTF-8"))
    {:elf-record elf-record :bundle bundle :verification bundle-ver}))

(defn build-sh21-meta-module
  "Construct an authentic :uniform/meta-compiler-module record from live
  verified Core and ELF64/B13 artifacts for SH-21 meta-compiler legality checks."
  [component core-artifact elf-result source-sha256 source-bytes selected-id-set]
  (let [profile (or (get-in elf-result [:bundle :profile])
                    (get-in core-artifact [:module :profile]))
        effects (set (get-in core-artifact [:module :effects]))
        capabilities (set (get-in core-artifact [:module :capabilities]))
        core-id (:artifact-id core-artifact)
        ir-sha (get-in elf-result [:elf-record :ir-sha256])
        obj-sha (get-in elf-result [:elf-record :object-sha256])
        lineage (vec (distinct (remove nil? [source-sha256 core-id ir-sha obj-sha])))
        deps (filterv selected-id-set
                      (get cohort-dependencies (:component-id component) []))
        span {:source-id source-sha256
              :start 0
              :end (long (max 0 (or source-bytes 0)))}]
    {:artifact :uniform/meta-compiler-module
     :module-id (:component-id component)
     :profile profile
     :source-content-id source-sha256
     :compiler-artifact-id core-id
     :compiler-lineage lineage
     :effects effects
     :capabilities capabilities
     :dependencies deps
     :build-inputs []
     :pass-contract {:pass-id :sh21-frontend-to-elf64-b13-pipeline
                     :profile profile
                     :input :uniform/authenticated-source-module
                     :output :uniform/sh20-authenticated-module-b13-bundle-template
                     :requires #{:source-bytes :declared-profile-meta :canonical-core}
                     :preserves #{:source-spans :origin-chain :safety-runtime-checks :module-provenance}
                     :invalidates #{:unverified-surface-forms}
                     :regenerates #{:typed-core :verified-effects :verified-ownership
                                    :verified-safety :verified-mir :optimized-mir
                                    :x86_64-linux-llvm-ir :elf64-relocatable-object
                                    :b13-provenance-bundle}
                     :artifacts (vec (remove nil? [core-id ir-sha obj-sha]))}
     :generated-code [{:generated-id obj-sha
                       :target-profile profile
                       :recheck-boundary :ordinary-compiler-pipeline
                       :recheck-required true
                       :safety-provenance {:generator-id :uniform/b3-llvm-x86_64-linux-elf64
                                           :safety-outcome :runtime-checked}
                       :source-span span
                       :origin-chain lineage}]
     :runtime-assumptions #{:bounded-allocation
                            :runtime-provider-descriptors-only
                            :no-ambient-authority}
     :compile-time-captures []
     :source-span span
     :origin-chain (vec (remove nil? [source-sha256 core-id]))
     :actual-source-path (:source-path component)}))

(defn- load-or-compile-meta-plan [root]
  (let [t0 (System/nanoTime)
        _ (progress! {:component :meta-implementation :stage :meta-plan :status :started})
        path (canonical root meta-legality-source-path)
        plan (compile-source-plan path (slurp path :encoding "UTF-8"))
        elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
    (progress! {:component :meta-implementation :stage :meta-plan :status :ready
                :elapsed-ms elapsed-ms})
    plan))

(defn- invoke-meta-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-sh21-meta-legality-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn run-cohort-meta-legality!
  "Execute SH-21 meta-compiler legality check and verification over accumulated
  modules through the Uniform-authored meta_compiler_legality.uform Stage2 plan."
  [meta-plan program-id modules emit-dir component-id enter-stage!]
  (let [modules (vec modules)
        program {:artifact :uniform/sh21-meta-program
                 :program-id program-id
                 :hermetic true
                 :module-order (mapv :module-id modules)
                 :modules modules}
        t0 (System/nanoTime)
        _ (enter-stage! :meta-legality)
        result (invoke-meta-plan meta-plan 'sh21-check-program [program])
        _ (progress! {:component component-id
                      :stage :meta-legality
                      :status (:status result)
                      :module-count (count modules)
                      :elapsed-ms (quot (- (System/nanoTime) t0) 1000000)})
        _ (require-compiler-result! result :accepted "Current SH-21 meta-legality")
        v0 (System/nanoTime)
        _ (enter-stage! :meta-legality-verification)
        verification (invoke-meta-plan meta-plan 'sh21-verify-result [program result])
        _ (progress! {:component component-id
                      :stage :meta-legality-verification
                      :status (:status verification)
                      :elapsed-ms (quot (- (System/nanoTime) v0) 1000000)})
        _ (require-compiler-result! verification :passed "Current SH-21 meta-legality verification")]
    (when emit-dir
      (let [out-dir (io/file (str emit-dir))]
        (.mkdirs out-dir)
        (spit (io/file out-dir "sh21-meta-legality.edn")
              (pr-str {:program-id program-id
                       :result result
                       :verification verification})
              :encoding "UTF-8")))
    {:program program
     :result result
     :verification verification}))

(defn- parse-nm-symbols [out]
  (->> (str/split-lines (or out ""))
       (map str/trim)
       (remove str/blank?)
       (remove #(str/ends-with? % ":"))
       (keep (fn [line]
               (let [tok (last (str/split line #"\s+"))]
                 (when (and (not (str/blank? tok))
                            (not (str/starts-with? tok ".")))
                   tok))))
       set))

(defn inspect-elf64-object-symbols
  "Run /usr/bin/nm to extract defined and undefined ELF64 symbol sets for an object file."
  [obj-file]
  (let [nm (if (.canExecute (io/file "/usr/bin/nm")) "/usr/bin/nm" "nm")
        path (.getAbsolutePath (io/file obj-file))
        def-res (shell/sh nm "--defined-only" path)
        undef-res (shell/sh nm "-u" path)]
    (when-not (and (zero? (:exit def-res)) (zero? (:exit undef-res)))
      (throw (ex-info "nm failed while inspecting ELF64 object symbols"
                      {:id "B13-ARCHIVE-NM-FAILED"
                       :path path
                       :defined def-res
                       :undefined undef-res})))
    (let [defined (parse-nm-symbols (:out def-res))
          undefined (parse-nm-symbols (:out undef-res))]
      {:defined defined
       :undefined undefined
       :defined-count (count defined)
       :undefined-count (count undefined)})))

(defn emit-and-verify-native-runtime-and-archive!
  "Emit Uniform SH-19 runtime ABI LLVM IR -> uniform_rt.o, build libuniform_rt.a and
  libuniform_compiler_frontend.a with /usr/bin/ar rcS, and verify global symbol closure."
  [llvm-plan emitted-objects archive-dir enter-stage!]
  (let [ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
        keep-files? (some? archive-dir)
        out-dir (if keep-files?
                  (io/file (str archive-dir))
                  (.toFile (Files/createTempDirectory
                            "uniform-archive-out"
                            (make-array java.nio.file.attribute.FileAttribute 0))))]
    (.mkdirs out-dir)
    (try
      (let [rt-t0 (System/nanoTime)
            _ (enter-stage! :runtime-abi-emission)
            rt-mod (invoke-llvm-plan llvm-plan 'b3-build-runtime-abi-llvm-module [])
            _ (require-compiler-result! rt-mod :accepted "Current SH-19 runtime ABI LLVM")
            rt-ver (invoke-llvm-plan llvm-plan 'b3-verify-runtime-abi-llvm-module [rt-mod])
            _ (require-compiler-result! rt-ver :passed "Current SH-19 runtime ABI verification")
            rt-ll (io/file out-dir "uniform_rt.ll")
            rt-o (io/file out-dir "uniform_rt.o")
            rt-elf (emit-and-verify-elf64-object!
                    {:header-lines (:ir-lines rt-mod)
                     :declaration-lines []
                     :function-order []
                     :functions {}}
                    {:ir-file rt-ll :obj-file rt-o})
            _ (progress! {:component :runtime-abi
                          :stage :runtime-abi-emission
                          :status :emitted
                          :object-bytes (:object-byte-count rt-elf)
                          :object-sha256 (:object-sha256 rt-elf)
                          :elapsed-ms (quot (- (System/nanoTime) rt-t0) 1000000)})
            ar-t0 (System/nanoTime)
            _ (enter-stage! :archive-linking)
            rt-archive (io/file out-dir "libuniform_rt.a")
            fe-archive (io/file out-dir "libuniform_compiler_frontend.a")
            _ (doseq [f [rt-archive fe-archive]]
                (when (.exists f) (.delete f)))
            all-obj-files (conj (mapv #(io/file (:obj-file %)) emitted-objects) rt-o)
            rt-ar-res (shell/sh ar "rcS" (.getAbsolutePath rt-archive) (.getAbsolutePath rt-o))
            _ (when-not (zero? (:exit rt-ar-res))
                (throw (ex-info "Failed creating libuniform_rt.a"
                                {:id "B13-ARCHIVE-CREATE-FAILED" :result rt-ar-res})))
            fe-ar-res (apply shell/sh ar "rcS" (.getAbsolutePath fe-archive)
                             (mapv #(.getAbsolutePath ^java.io.File %) all-obj-files))
            _ (when-not (zero? (:exit fe-ar-res))
                (throw (ex-info "Failed creating libuniform_compiler_frontend.a"
                                {:id "B13-ARCHIVE-CREATE-FAILED" :result fe-ar-res})))
            rt-list (shell/sh ar "t" (.getAbsolutePath rt-archive))
            fe-list (shell/sh ar "t" (.getAbsolutePath fe-archive))
            rt-members (vec (remove str/blank? (str/split-lines (:out rt-list))))
            fe-members (vec (remove str/blank? (str/split-lines (:out fe-list))))
            _ (when-not (and (zero? (:exit rt-list))
                             (zero? (:exit fe-list))
                             (= ["uniform_rt.o"] rt-members)
                             (= (count all-obj-files) (count fe-members)))
                (throw (ex-info "Archive member listing mismatch"
                                {:id "B13-ARCHIVE-MEMBER-MISMATCH"
                                 :expected-count (count all-obj-files)
                                 :rt-members rt-members
                                 :fe-members fe-members})))
            rt-ar-bytes (Files/readAllBytes (.toPath rt-archive))
            fe-ar-bytes (Files/readAllBytes (.toPath fe-archive))
            _ (progress! {:component :runtime-abi
                          :stage :archive-linking
                          :status :passed
                          :member-count (count fe-members)
                          :runtime-archive-bytes (alength rt-ar-bytes)
                          :frontend-archive-bytes (alength fe-ar-bytes)
                          :elapsed-ms (quot (- (System/nanoTime) ar-t0) 1000000)})
            sym-t0 (System/nanoTime)
            _ (enter-stage! :archive-symbol-verification)
            per-obj (mapv (fn [^java.io.File f]
                            (assoc (inspect-elf64-object-symbols f) :file (.getName f)))
                          all-obj-files)
            all-def-vec (into [] (mapcat :defined) per-obj)
            freq (frequencies all-def-vec)
            duplicates (vec (sort (keep (fn [[sym c]] (when (> c 1) sym)) freq)))
            _ (when (seq duplicates)
                (throw (ex-info "Duplicate ELF64 defined symbols across archive members"
                                {:id "B13-ARCHIVE-DUPLICATE-SYMBOL"
                                 :duplicates duplicates})))
            all-defined (set all-def-vec)
            all-undefined (into #{} (mapcat :undefined) per-obj)
            unresolved (vec (sort (set/difference all-undefined all-defined)))
            _ (when (seq unresolved)
                (throw (ex-info "Unresolved external ELF64 symbols remain across archive"
                                {:id "B13-ARCHIVE-UNRESOLVED-SYMBOL"
                                 :unresolved unresolved})))
            expected-def-count (+ (count (:exported-symbols rt-mod))
                                  (reduce + 0 (map :function-count emitted-objects)))
            _ (when-not (= (count all-defined) expected-def-count)
                (throw (ex-info "ELF64 defined symbol count mismatch against lowered modules + runtime ABI"
                                {:id "B13-ARCHIVE-SYMBOL-COUNT"
                                 :expected expected-def-count
                                 :observed (count all-defined)})))
            summary {:artifact :uniform/sh19-native-runtime-and-archive-verification
                     :status :passed
                     :runtime-object-sha256 (:object-sha256 rt-elf)
                     :runtime-object-bytes (:object-byte-count rt-elf)
                     :runtime-archive-sha256 (str "sha256:" (sha256 rt-ar-bytes))
                     :runtime-archive-bytes (alength rt-ar-bytes)
                     :frontend-archive-sha256 (str "sha256:" (sha256 fe-ar-bytes))
                     :frontend-archive-bytes (alength fe-ar-bytes)
                     :member-count (count fe-members)
                     :members fe-members
                     :defined-symbol-count (count all-defined)
                     :duplicate-symbol-count 0
                     :unresolved-symbol-count 0
                     :resolved-runtime-symbols (vec (sort all-undefined))}
            _ (progress! {:component :runtime-abi
                          :stage :archive-symbol-verification
                          :status :passed
                          :defined-symbol-count (count all-defined)
                          :duplicate-symbol-count 0
                          :unresolved-symbol-count 0
                          :elapsed-ms (quot (- (System/nanoTime) sym-t0) 1000000)})]
        (when keep-files?
          (spit (io/file out-dir "archive-manifest.edn") (pr-str summary) :encoding "UTF-8"))
        summary)
      (finally
        (when-not keep-files?
          (doseq [f (reverse (file-seq out-dir))]
            (.delete f)))))))

(defn- load-or-compile-native-datum-plan [root cache-dir cache-context-id b3-native-sha]
  (let [plan-key (when cache-dir
                   (stage-cache-key cache-context-id {:component-id :native-datum-codegen
                                                      :source-path b3-native-source-path}
                                    :native-datum-plan b3-native-sha nil))
        cached (read-stage-cache cache-dir {:component-id :native-datum-codegen} :native-datum-plan plan-key)]
    (if cached
      (do
        (progress! {:component :native-datum-codegen :stage :native-datum-plan :status :cached :cache :hit :elapsed-ms 0})
        cached)
      (let [t0 (System/nanoTime)
            _ (progress! {:component :native-datum-codegen :stage :native-datum-plan :status :started})
            path (canonical root b3-native-source-path)
            plan (compile-source-plan path (slurp path :encoding "UTF-8"))
            elapsed-ms (quot (- (System/nanoTime) t0) 1000000)]
        (progress! {:component :native-datum-codegen :stage :native-datum-plan :status :ready
                    :elapsed-ms elapsed-ms})
        (when (> elapsed-ms 15000)
          (write-stage-cache! cache-dir {:component-id :native-datum-codegen} :native-datum-plan plan-key plan))
        plan))))

(defn- invoke-native-datum-plan [plan function arguments]
  (api 'p15-s23-stage2-runtime-execute-function
       {:engine :uniform-b3-native-datum-probe
        :compiler-artifact-plan? true}
       plan function arguments))

(defn- run-module-native-datum-elf! [native-plan component core opt-mir opt-mir-ver emit-dir capture-b64? enter-stage!]
  (let [canonical-core (or (:canonical-core-artifact core)
                           (get-in core [:uniform-core-boundary :canonical-core-artifact]))
        lower-t0 (System/nanoTime)
        _ (enter-stage! :native-datum-lowering)
        native-mod (invoke-native-datum-plan native-plan 'b3-lower-native-datum-module
                                             [canonical-core opt-mir opt-mir-ver])
        _ (progress! {:component (:component-id component)
                      :stage :native-datum-lowering
                      :status (:status native-mod)
                      :function-count (count (:functions native-mod))
                      :def-count (:def-count native-mod)
                      :elapsed-ms (quot (- (System/nanoTime) lower-t0) 1000000)})
        _ (require-compiler-result! native-mod :accepted "Current B3 native datum codegen")
        ver-t0 (System/nanoTime)
        _ (enter-stage! :native-datum-verification)
        native-ver (invoke-native-datum-plan native-plan 'b3-verify-native-datum-module
                                             [canonical-core opt-mir opt-mir-ver native-mod])
        _ (progress! {:component (:component-id component)
                      :stage :native-datum-verification
                      :status (:status native-ver)
                      :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
        _ (require-compiler-result! native-ver :passed "Current B3 native datum verification")
        elf-t0 (System/nanoTime)
        _ (enter-stage! :native-datum-elf-emission)
        comp-name (name (:component-id component))
        comp-dir (when emit-dir (io/file (str emit-dir) comp-name))
        ir-file (when comp-dir (io/file comp-dir (str comp-name ".ll")))
        temp-obj (when (and capture-b64? (nil? comp-dir))
                   (.toFile (Files/createTempFile "uniform-native-obj-" ".o"
                                                  (make-array java.nio.file.attribute.FileAttribute 0))))
        obj-file (or (when comp-dir (io/file comp-dir (str comp-name ".o"))) temp-obj)]
    (try
      (let [elf-record (emit-and-verify-elf64-object! native-mod (cond-> {}
                                                                     ir-file (assoc :ir-file ir-file)
                                                                     obj-file (assoc :obj-file obj-file)))
            obj-b64 (when (and capture-b64? obj-file)
                      (.encodeToString (java.util.Base64/getEncoder)
                                       (Files/readAllBytes (.toPath obj-file))))
            _ (progress! {:component (:component-id component)
                          :stage :native-datum-elf-emission
                          :status :emitted
                          :object-bytes (:object-byte-count elf-record)
                          :object-sha256 (:object-sha256 elf-record)
                          :elapsed-ms (quot (- (System/nanoTime) elf-t0) 1000000)})]
        {:native-mod native-mod
         :verification native-ver
         :elf-record elf-record
         :obj-file (when comp-dir obj-file)
         :object-b64 obj-b64
         :function-count (count (:functions native-mod))
         :def-count (:def-count native-mod)})
      (finally
        (when (and temp-obj (.exists temp-obj))
          (.delete temp-obj))))))

(defn emit-and-verify-native-datum-archive!
  "Emit Uniform M6B datum runtime LLVM IR -> uniform_rt_datum.o, build
  libuniform_rt_datum.a and libuniform_compiler_frontend_native.a with /usr/bin/ar rcS,
  and inspect global ELF64 symbol closure via /usr/bin/nm."
  [native-plan emitted-objects archive-dir enter-stage!]
  (let [ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
        keep-files? (some? archive-dir)
        out-dir (if keep-files?
                  (io/file (str archive-dir))
                  (.toFile (Files/createTempDirectory
                            "uniform-native-datum-archive-out"
                            (make-array java.nio.file.attribute.FileAttribute 0))))]
    (.mkdirs out-dir)
    (try
      (let [rt-t0 (System/nanoTime)
            _ (enter-stage! :native-datum-runtime-emission)
            rt-mod (invoke-native-datum-plan native-plan 'b3-build-datum-runtime-llvm-module [])
            _ (require-compiler-result! rt-mod :accepted "Current M6B datum runtime LLVM")
            rt-ver (invoke-native-datum-plan native-plan 'b3-verify-datum-runtime-llvm-module [rt-mod])
            _ (require-compiler-result! rt-ver :passed "Current M6B datum runtime verification")
            rt-ll (io/file out-dir "uniform_rt_datum.ll")
            rt-o (io/file out-dir "uniform_rt_datum.o")
            rt-elf (emit-and-verify-elf64-object! rt-mod {:ir-file rt-ll :obj-file rt-o})
            _ (progress! {:component :native-datum-runtime
                          :stage :native-datum-runtime-emission
                          :status :emitted
                          :object-bytes (:object-byte-count rt-elf)
                          :object-sha256 (:object-sha256 rt-elf)
                          :elapsed-ms (quot (- (System/nanoTime) rt-t0) 1000000)})
            ar-t0 (System/nanoTime)
            _ (enter-stage! :native-datum-archive-linking)
            rt-archive (io/file out-dir "libuniform_rt_datum.a")
            fe-archive (io/file out-dir "libuniform_compiler_frontend_native.a")
            _ (doseq [f [rt-archive fe-archive]]
                (when (.exists f) (.delete f)))
            all-obj-files (conj (mapv #(io/file (:obj-file %)) emitted-objects) rt-o)
            rt-ar-res (shell/sh ar "rcS" (.getAbsolutePath rt-archive) (.getAbsolutePath rt-o))
            _ (when-not (zero? (:exit rt-ar-res))
                (throw (ex-info "Failed creating libuniform_rt_datum.a"
                                {:id "B13-ARCHIVE-CREATE-FAILED" :result rt-ar-res})))
            fe-ar-res (apply shell/sh ar "rcS" (.getAbsolutePath fe-archive)
                             (mapv #(.getAbsolutePath ^java.io.File %) all-obj-files))
            _ (when-not (zero? (:exit fe-ar-res))
                (throw (ex-info "Failed creating libuniform_compiler_frontend_native.a"
                                {:id "B13-ARCHIVE-CREATE-FAILED" :result fe-ar-res})))
            fe-list (shell/sh ar "t" (.getAbsolutePath fe-archive))
            fe-members (vec (remove str/blank? (str/split-lines (:out fe-list))))
            _ (when-not (and (zero? (:exit fe-list))
                             (= (count all-obj-files) (count fe-members)))
                (throw (ex-info "Native datum archive member listing mismatch"
                                {:id "B13-ARCHIVE-MEMBER-MISMATCH"
                                 :expected-count (count all-obj-files)
                                 :fe-members fe-members})))
            rt-ar-bytes (Files/readAllBytes (.toPath rt-archive))
            fe-ar-bytes (Files/readAllBytes (.toPath fe-archive))
            _ (progress! {:component :native-datum-runtime
                          :stage :native-datum-archive-linking
                          :status :passed
                          :member-count (count fe-members)
                          :runtime-archive-bytes (alength rt-ar-bytes)
                          :frontend-archive-bytes (alength fe-ar-bytes)
                          :elapsed-ms (quot (- (System/nanoTime) ar-t0) 1000000)})
            sym-t0 (System/nanoTime)
            _ (enter-stage! :native-datum-archive-symbol-verification)
            per-obj (mapv (fn [^java.io.File f]
                            (assoc (inspect-elf64-object-symbols f) :file (.getName f)))
                          all-obj-files)
            all-def-vec (into [] (mapcat :defined) per-obj)
            freq (frequencies all-def-vec)
            duplicates (vec (sort (keep (fn [[sym c]] (when (> c 1) sym)) freq)))
            _ (when (seq duplicates)
                (throw (ex-info "Duplicate ELF64 defined symbols across native datum archive members"
                                {:id "B13-ARCHIVE-DUPLICATE-SYMBOL"
                                 :duplicates duplicates})))
            all-defined (set all-def-vec)
            all-undefined (into #{} (mapcat :undefined) per-obj)
            allowed-libc #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit" "fopen" "fwrite" "fclose" "realloc" "system"}
            unresolved (vec (sort (set/difference all-undefined (set/union all-defined allowed-libc))))
            _ (when (seq unresolved)
                (throw (ex-info "Unresolved non-libc ELF64 symbols remain across native datum archive"
                                {:id "B13-ARCHIVE-UNRESOLVED-SYMBOL"
                                 :unresolved unresolved})))
            resolved-libc (vec (sort (set/intersection all-undefined allowed-libc)))
            summary {:artifact :uniform/m6b-native-datum-archive-verification
                     :status :passed
                     :runtime-object-sha256 (:object-sha256 rt-elf)
                     :runtime-object-bytes (:object-byte-count rt-elf)
                     :runtime-archive-sha256 (str "sha256:" (sha256 rt-ar-bytes))
                     :runtime-archive-bytes (alength rt-ar-bytes)
                     :frontend-archive-sha256 (str "sha256:" (sha256 fe-ar-bytes))
                     :frontend-archive-bytes (alength fe-ar-bytes)
                     :member-count (count fe-members)
                     :members fe-members
                     :defined-symbol-count (count all-defined)
                     :duplicate-symbol-count 0
                     :unresolved-non-libc-symbol-count 0
                     :resolved-libc-symbols resolved-libc}
            _ (progress! {:component :native-datum-runtime
                          :stage :native-datum-archive-symbol-verification
                          :status :passed
                          :defined-symbol-count (count all-defined)
                          :duplicate-symbol-count 0
                          :unresolved-non-libc-symbol-count 0
                          :elapsed-ms (quot (- (System/nanoTime) sym-t0) 1000000)})]
        (when keep-files?
          (spit (io/file out-dir "native-archive-manifest.edn") (pr-str summary) :encoding "UTF-8"))
        summary)
      (finally
        (when-not keep-files?
          (doseq [f (reverse (file-seq out-dir))]
            (.delete f)))))))

(defn- diagnostic [exception]
  (let [data (ex-data exception)]
    (merge (select-keys data [:id :reason :operator :function :expected-arity :actual-arity
                              :stage :source-span :facts :remediation :missing-fact :missing-fields
                              :cause-diagnostic :cause-message :contained-diagnostic :resource-failure?
                              :diagnostic :compiler-result-status :failed-checks :upstream-verification])
           {:message (.getMessage exception)
            :class (.getName (class exception))})))

(defn classify-failure
  "Unknown failures remain blockers until their actual owning edge is traced.
  A final-release refusal, a stale pin and an unavailable process cannot be
  promoted into compiler implementation work by a diagnostic name alone."
  [component stage exception]
  {:status :blocked
   :failure {:id (or (:id (ex-data exception)) "COMPILER-PROBE-UNCLASSIFIED")
             :kind (cond
                     (= "P18T04007" (:id (ex-data exception))) :release-refusal
                     (or (instance? OutOfMemoryError exception)
                         (instance? StackOverflowError exception)
                         (:resource-failure? (ex-data exception))) :resource
                     (instance? java.io.IOException exception) :environment
                     :else :unclassified)
             :source (:source-path component)
             :producer (str stage)
             :consumer "Current-source canonical Core"
             :reason "The terminal diagnostic needs a source-grounded owning implementation before dispatch."
             :diagnostic (diagnostic exception)}})

(defn- observe-with-c7
  ([root retain-c7!]
   (observe-with-c7 root retain-c7! cohort nil :types nil))
  ([root retain-c7! selected-ids]
   (observe-with-c7 root retain-c7! selected-ids nil :types nil))
  ([root retain-c7! selected-ids cache-dir]
   (observe-with-c7 root retain-c7! selected-ids cache-dir :types nil))
  ([root retain-c7! selected-ids cache-dir through]
   (observe-with-c7 root retain-c7! selected-ids cache-dir through nil))
  ([root retain-c7! selected-ids cache-dir through emit-dir]
   (let [through (or through :types)
         target-ids (if (seq selected-ids) (vec (distinct selected-ids)) cohort)
         revision-result (shell/sh "git" "rev-parse" "HEAD" :dir root)
         source-revision (str/trim (:out revision-result))
         _ (when-not (and (zero? (:exit revision-result))
                          (re-matches #"[0-9a-f]{40}" source-revision))
             (throw (ex-info "Compiler source revision is unavailable"
                             {:id "COMPILER-PROBE-SOURCE" :terminal revision-result})))
         stage (atom :catalog)
         current (atom nil)
         completed (atom [])
         type-requests (atom {})
         subject (atom nil)
         closure (atom [])
         source-identities (atom {})
         source-changed? (atom false)
         execution-inputs* (atom (execution-inputs root {:route {:closure []}}))
         frontend-host-input-id* (atom (frontend-host-input-id root))
         cache-context-id (when cache-dir
                            (stage-cache-context-id root @frontend-host-input-id*))
         c7-sha (when cache-dir (input-sha256 root c7-source-path))
         effects-sha (when (and cache-dir (through-includes? through :effects))
                       (input-sha256 root effects-source-path))
         c8-sha (when (and cache-dir (through-includes? through :effects))
                  (input-sha256 root c8-source-path))
         c9-sha (when (and cache-dir (through-includes? through :ownership))
                  (input-sha256 root c9-source-path))
         c10-sha (when (and cache-dir (through-includes? through :safety))
                   (input-sha256 root c10-source-path))
         c11-sha (when (and cache-dir (through-includes? through :mir))
                   (input-sha256 root c11-source-path))
         c13-sha (when (and cache-dir (through-includes? through :opt-mir))
                   (input-sha256 root c13-source-path))
         b3-sha (when (and cache-dir (through-includes? through :llvm))
                  (input-sha256 root b3-source-path))
         b3-native-sha (when (and cache-dir (through-includes? through :native-elf))
                         (input-sha256 root b3-native-source-path))
         b13-sha (when (and cache-dir (through-includes? through :elf))
                   (input-sha256 root b13-source-path))
         native-fast-mode? (and cache-dir (nil? retain-c7!) (through-includes? through :native-elf))
         stage-cache-dir (if native-fast-mode? nil cache-dir)
         effects-plan* (delay (load-or-compile-effects-plan root stage-cache-dir cache-context-id effects-sha))
         ownership-plan* (delay (load-or-compile-ownership-plan root stage-cache-dir cache-context-id c9-sha))
         safety-plan* (delay (load-or-compile-safety-plan root stage-cache-dir cache-context-id c10-sha))
         mir-plan* (delay (load-or-compile-mir-plan root stage-cache-dir cache-context-id c11-sha))
         opt-mir-plan* (delay (load-or-compile-opt-mir-plan root stage-cache-dir cache-context-id c13-sha))
         llvm-plan* (delay (load-or-compile-llvm-plan root stage-cache-dir cache-context-id b3-sha))
         b3-native-plan* (delay (load-or-compile-native-datum-plan root cache-dir cache-context-id b3-native-sha))
         b13-plan* (delay (load-or-compile-b13-plan root stage-cache-dir cache-context-id b13-sha))
         meta-plan* (delay (load-or-compile-meta-plan root))
         meta-modules (atom [])
         last-meta-result (atom nil)
         archive-mode? (through-includes? through :archive)
         native-archive-mode? (through-includes? through :native-archive)
         temp-emit-dir (when (and (or archive-mode? native-archive-mode?) (nil? emit-dir))
                         (.toFile (Files/createTempDirectory
                                   "uniform-probe-archive-objs"
                                   (make-array java.nio.file.attribute.FileAttribute 0))))
         effective-emit-dir (or emit-dir (when temp-emit-dir (.getAbsolutePath temp-emit-dir)))
         emitted-objects (atom [])
         emitted-native-objects (atom [])
         outcome
         (try
           (reset! closure (catalog root))
           (when-not (and (vector? @closure) (seq @closure)
                          (every? #(and (:component-id %) (string? (:source-path %))) @closure))
             (throw (ex-info "Existing SH25 source catalog is malformed" {:id "COMPILER-PROBE-CATALOG"})))
           (reset! closure (binding [*frontend-source-identities* source-identities
                                     *frontend-source-changed?* source-changed?]
                             (source-closure root @closure target-ids)))
           (when (some (fn [{:keys [path] :as source}]
                         (when-let [initial (some #(when (= path (:path %)) %) @execution-inputs*)]
                           (not= initial source)))
                       (vals @source-identities))
             (reset! source-changed? true))
           (reset! execution-inputs* (captured-execution-inputs root @closure
                                                                @execution-inputs* source-identities))
           (reset! stage :current-emitter)
           (let [emitter (current-emitter root)
                 reader (canonical root reader-path)
                 invocation {:reader-source-path reader
                             :authenticated-envelope-options {:source :development-current}
                             :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                                       :source-path (canonical root syntax-path)}
                             :macro-source-mode :development-current}]
             (with-bindings {(requiring-resolve 'uniform.bootstrap/*p15-s23-stage2-compiler-artifact-binding*) emitter
                             (requiring-resolve 'uniform.bootstrap/*application-reader-owner*) (atom nil)}
               (api 'p15-s23-with-stage2-plan-emission-context
                    (fn []
                      (loop [remaining @closure resolved {}]
                 (if-let [component (first remaining)]
                   (let [component-started (System/nanoTime)
                         later (next remaining)
                         remaining-imports (into #{} (mapcat :source-imports) later)
                         module (:source-module component)
                         path (canonical root (:source-path component))
                         bytes (Files/readAllBytes (.toPath (io/file path)))
                         _ (binding [*frontend-source-identities* source-identities
                                     *frontend-source-changed?* source-changed?]
                             (capture-frontend-source! (:source-path component) bytes))
                         text (String. bytes "UTF-8")
                         source-sha256 (sha256 (.getBytes text "UTF-8"))
                         _ (reset! current component)
                         _ (reset! subject {:source-path (:source-path component)
                                            :source-sha256 source-sha256})
                         native-elf-key (when (and native-fast-mode?
                                                   (empty? (:source-imports component))
                                                   (not (contains? remaining-imports module)))
                                          (stage-cache-key
                                           cache-context-id component :native-datum-elf source-sha256
                                           [c7-sha effects-sha c8-sha c9-sha c10-sha c11-sha c13-sha b3-native-sha]))
                         cached-native-elf (when native-elf-key
                                             (read-stage-cache cache-dir component :native-datum-elf native-elf-key))]
                     (if cached-native-elf
                       (let [comp-name (name (:component-id component))
                             obj-bytes (.decode (java.util.Base64/getDecoder) ^String (:object-b64 cached-native-elf))
                             header (parse-elf64-header obj-bytes)
                             actual-sha (str "sha256:" (sha256 obj-bytes))
                             expected-sha (get-in cached-native-elf [:elf-record :object-sha256])]
                         (when-not (and (= :x86_64 (:elf-machine header))
                                        (= expected-sha actual-sha))
                           (throw (ex-info "Cached native ELF64 object failed integrity verification"
                                           {:id "B3-NATIVE-CACHE-INTEGRITY"
                                            :component (:component-id component)
                                            :expected expected-sha
                                            :actual actual-sha})))
                         (let [obj-file (when effective-emit-dir
                                          (let [f (io/file (str effective-emit-dir) comp-name (str comp-name ".o"))]
                                            (when-let [p (.getParentFile f)] (.mkdirs p))
                                            (Files/write (.toPath f) obj-bytes (make-array java.nio.file.OpenOption 0))
                                            f))]
                           (when (and native-archive-mode? obj-file)
                             (swap! emitted-native-objects conj
                                    {:component-id (:component-id component)
                                     :obj-file obj-file
                                     :function-count (:function-count cached-native-elf)
                                     :def-count (:def-count cached-native-elf)
                                     :object-sha256 actual-sha}))
                           (swap! completed conj
                                  {:component-id (:component-id component)
                                   :source-path (:source-path component)
                                   :source-sha256 source-sha256
                                   :status :accepted
                                   :object-sha256 actual-sha
                                   :object-bytes (alength obj-bytes)
                                   :function-count (:function-count cached-native-elf)
                                   :def-count (:def-count cached-native-elf)})
                           (reset! stage :native-datum-elf-emission)
                           (progress! {:component (:component-id component)
                                       :stage :native-datum-elf-emission
                                       :status :cached :cache :hit
                                       :object-bytes (alength obj-bytes)
                                       :elapsed-ms (quot (- (System/nanoTime) component-started) 1000000)})
                           (recur later (select-keys resolved remaining-imports))))
                       (let [_ (reset! stage :current-frontend)
                             res-t0 (System/nanoTime)
                             res-upstream (mapv (fn [m] [m (get-in resolved [m :artifact-id])])
                                                (:source-imports component))
                             res-key (when stage-cache-dir
                                       (stage-cache-key cache-context-id component :current-frontend source-sha256 res-upstream))
                             cached-res (read-stage-cache stage-cache-dir component :current-frontend res-key)
                         _ (progress! (cond-> {:component (:component-id component) :stage @stage
                                               :status (if cached-res :cached :started)}
                                        cached-res (assoc :cache :hit)))
                         resolution (or cached-res
                                        (let [r (api 'compiler-c5-resolution-source-artifact
                                                     path text
                                                     (module-inputs component resolved)
                                                     reader invocation)]
                                          (progress! {:component (:component-id component) :stage @stage
                                                      :status (:status r)
                                                      :elapsed-ms (quot (- (System/nanoTime) res-t0) 1000000)})
                                          (require-compiler-result! r :accepted "Current C5")
                                          (write-stage-cache! stage-cache-dir component :current-frontend res-key r)
                                          r))
                         _ (require-compiler-result! resolution :accepted "Current C5")
                         retained-resolution (select-keys (assoc resolved module resolution)
                                                          remaining-imports)
                         _ (reset! stage :canonical-core)
                         core-t0 (System/nanoTime)
                         core-key (when stage-cache-dir
                                    (stage-cache-key cache-context-id component :canonical-core source-sha256 (:artifact-id resolution)))
                         cached-core (read-stage-cache stage-cache-dir component :canonical-core core-key)
                         _ (progress! (cond-> {:component (:component-id component) :stage @stage
                                               :status (if cached-core :cached :started)}
                                        cached-core (assoc :cache :hit)))
                         core (or cached-core
                                  (let [c (api 'sh07-core-from-resolution-artifact resolution invocation)]
                                    (progress! {:component (:component-id component) :stage @stage
                                                :status (:status c)
                                                :elapsed-ms (quot (- (System/nanoTime) core-t0) 1000000)})
                                    (require-compiler-result! c :accepted "Current canonical Core")
                                    (when-not (and (= :accepted (:status resolution) (:status c))
                                                   (= :passed (get-in c [:uniform-core-boundary :template-verification :status])
                                                      (get-in c [:uniform-core-boundary :resolved-verification :status])))
                                      (throw (ex-info "Current-source frontend did not produce verified canonical Core"
                                                      {:id "COMPILER-PROBE-CORE" :resolution-status (:status resolution)
                                                       :core-status (:status c)})))
                                    (write-stage-cache! stage-cache-dir component :canonical-core core-key c)
                                    c))
                         _ (require-compiler-result! core :accepted "Current canonical Core")]
                     (when-not (and (= :accepted (:status resolution) (:status core))
                                    (= :passed (get-in core [:uniform-core-boundary :template-verification :status])
                                       (get-in core [:uniform-core-boundary :resolved-verification :status])))
                       (throw (ex-info "Current-source frontend did not produce verified canonical Core"
                                       {:id "COMPILER-PROBE-CORE" :resolution-status (:status resolution)
                                        :core-status (:status core)})))
                     (reset! stage :core-verification)
                     (let [ver-t0 (System/nanoTime)
                           ver-key (when stage-cache-dir
                                     (stage-cache-key cache-context-id component :core-verification source-sha256 (:artifact-id core)))
                           cached-report (read-stage-cache stage-cache-dir component :core-verification ver-key)
                           _ (progress! (cond-> {:component (:component-id component) :stage @stage
                                                 :status (if cached-report :cached :started)}
                                          cached-report (assoc :cache :hit)))
                           report (or cached-report
                                      (let [rep (api 'sh07-core-artifact-verification core invocation)]
                                        (progress! {:component (:component-id component) :stage @stage
                                                    :status (:status rep)
                                                    :elapsed-ms (quot (- (System/nanoTime) ver-t0) 1000000)})
                                        (when-not (= :passed (:status rep))
                                          (throw (ex-info "Fresh public SH07 verification failed"
                                                          {:id "COMPILER-PROBE-CORE-VERIFICATION"
                                                           :failed-checks (:failed-checks rep)
                                                           :upstream-verification
                                                           (select-keys (:upstream-verification rep)
                                                                        [:status :failed-checks])})))
                                        (write-stage-cache! stage-cache-dir component :core-verification ver-key rep)
                                        rep))
                           _ (when-not (= :passed (:status report))
                               (throw (ex-info "Fresh public SH07 verification failed"
                                               {:id "COMPILER-PROBE-CORE-VERIFICATION"
                                                :failed-checks (:failed-checks report)
                                                :upstream-verification
                                                (select-keys (:upstream-verification report)
                                                             [:status :failed-checks])})))
                           _ (swap! subject assoc
                                    :core-artifact-id (:artifact-id core)
                                    :core-verification (:status report)
                                    :recursion-components (get-in core [:uniform-core-boundary :canonical-core-artifact :recursion-components])
                                    :functions (mapv #(select-keys % [:ordinal :definition-name :function-syntax-id :function-core-node-id])
                                                     (get-in core [:uniform-core-boundary :canonical-core-artifact :function-records])))
                           request (type-request component core report @type-requests)
                           _ (when retain-c7!
                               (retain-c7! {:component component :subject @subject :request request}))
                           type-upstream-ids (mapv #(get-in % [:b47-context :verified-artifact-id])
                                                   (get-in request [:module-type-inputs :module-requests]))
                           type-key (when stage-cache-dir
                                      (stage-cache-key cache-context-id component :type-verification source-sha256
                                                       [(:artifact-id core) (:status report) c7-sha type-upstream-ids]))
                           cached-type (when (not retain-c7!)
                                         (read-stage-cache stage-cache-dir component :type-verification type-key))
                           type-result (if cached-type
                                         (let [_ (reset! stage :type-verification)
                                               _ (progress! {:component (:component-id component) :stage :type-verification
                                                             :status :cached :cache :hit})
                                               typed (:typed cached-type)
                                               summary (:verification-summary cached-type)]
                                           {:typed typed
                                            :verification (assoc summary :expected typed :candidate typed)})
                                         (let [res (run-function-types! (partial type-api 'invoke-c7) request
                                                                        (fn [next-stage]
                                                                          (reset! stage next-stage)
                                                                          (progress! {:component (:component-id component)
                                                                                      :stage next-stage :status :started})))]
                                           (when (and stage-cache-dir (not retain-c7!))
                                             (write-stage-cache! stage-cache-dir component :type-verification type-key
                                                                 {:typed (:typed res)
                                                                  :verification-summary (dissoc (:verification res) :expected :candidate)}))
                                           res))
                       effect-result
                       (when (through-includes? through :effects)
                         (let [{:keys [typed verification]} type-result
                               eff-key (when stage-cache-dir
                                         (stage-cache-key cache-context-id component :effect-verification source-sha256
                                                          [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha type-upstream-ids]))
                               cached-eff (read-stage-cache stage-cache-dir component :effect-verification eff-key)]
                           (if cached-eff
                             (do
                               (reset! stage :effect-verification)
                               (progress! {:component (:component-id component) :stage :effect-verification
                                             :status :cached :cache :hit})
                               {:effected (:effected cached-eff)
                                :verification (assoc (:verification-summary cached-eff)
                                                     :expected (:effected cached-eff)
                                                     :candidate (:effected cached-eff))})
                             (let [{:keys [effected verification] :as res}
                                   (run-body-effects! @effects-plan* component request typed verification
                                                      (fn [next-stage]
                                                        (reset! stage next-stage)
                                                        (progress! {:component (:component-id component)
                                                                    :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :effect-verification eff-key
                                                   {:effected effected
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       ownership-result
                       (when (through-includes? through :ownership)
                         (let [{:keys [effected verification]} effect-result
                               own-key (when stage-cache-dir
                                         (stage-cache-key cache-context-id component :ownership-verification source-sha256
                                                          [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha c9-sha type-upstream-ids]))
                               cached-own (read-stage-cache stage-cache-dir component :ownership-verification own-key)]
                           (if cached-own
                             (do
                               (reset! stage :ownership-verification)
                               (progress! {:component (:component-id component) :stage :ownership-verification
                                           :status :cached :cache :hit})
                               {:owned (:owned cached-own)
                                :verification (assoc (:verification-summary cached-own)
                                                     :expected (:owned cached-own)
                                                     :candidate (:owned cached-own))})
                             (let [{:keys [owned verification] :as res}
                                   (run-module-ownership! @ownership-plan* component effected verification
                                                          (fn [next-stage]
                                                            (reset! stage next-stage)
                                                            (progress! {:component (:component-id component)
                                                                        :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :ownership-verification own-key
                                                   {:owned owned
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       safety-result
                       (when (through-includes? through :safety)
                         (let [{:keys [effected] effect-ver :verification} effect-result
                               {:keys [owned] ownership-ver :verification} ownership-result
                               safe-key (when stage-cache-dir
                                          (stage-cache-key cache-context-id component :safety-verification source-sha256
                                                           [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha c9-sha c10-sha type-upstream-ids]))
                               cached-safe (read-stage-cache stage-cache-dir component :safety-verification safe-key)]
                           (if cached-safe
                             (do
                               (reset! stage :safety-verification)
                               (progress! {:component (:component-id component) :stage :safety-verification
                                           :status :cached :cache :hit})
                               {:safety (:safety cached-safe)
                                :verification (assoc (:verification-summary cached-safe)
                                                     :expected (:safety cached-safe)
                                                     :candidate (:safety cached-safe))})
                             (let [{:keys [safety verification] :as res}
                                   (run-module-safety! @safety-plan* component effected effect-ver owned ownership-ver
                                                       (fn [next-stage]
                                                         (reset! stage next-stage)
                                                         (progress! {:component (:component-id component)
                                                                     :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :safety-verification safe-key
                                                   {:safety safety
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       mir-result
                       (when (through-includes? through :mir)
                         (let [{:keys [effected] effect-ver :verification} effect-result
                               {:keys [owned] ownership-ver :verification} ownership-result
                               {:keys [safety] safety-ver :verification} safety-result
                               mir-key (when stage-cache-dir
                                         (stage-cache-key cache-context-id component :mir-verification source-sha256
                                                          [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha c9-sha c10-sha c11-sha type-upstream-ids]))
                               cached-mir (read-stage-cache stage-cache-dir component :mir-verification mir-key)]
                           (if cached-mir
                             (do
                               (reset! stage :mir-verification)
                               (progress! {:component (:component-id component) :stage :mir-verification
                                           :status :cached :cache :hit})
                               {:mir (:mir cached-mir)
                                :verification (assoc (:verification-summary cached-mir)
                                                     :expected (:mir cached-mir)
                                                     :candidate (:mir cached-mir))})
                             (let [{:keys [mir verification] :as res}
                                   (run-module-mir! @mir-plan* component effected effect-ver owned ownership-ver safety safety-ver
                                                    (fn [next-stage]
                                                      (reset! stage next-stage)
                                                      (progress! {:component (:component-id component)
                                                                  :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :mir-verification mir-key
                                                   {:mir mir
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       opt-mir-result
                       (when (through-includes? through :opt-mir)
                         (let [{:keys [mir] mir-ver :verification} mir-result
                               opt-key (when stage-cache-dir
                                         (stage-cache-key cache-context-id component :mir-optimization-verification source-sha256
                                                          [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha c9-sha c10-sha c11-sha c13-sha type-upstream-ids]))
                               cached-opt (read-stage-cache stage-cache-dir component :mir-optimization-verification opt-key)]
                           (if cached-opt
                             (do
                               (reset! stage :mir-optimization-verification)
                               (progress! {:component (:component-id component) :stage :mir-optimization-verification
                                           :status :cached :cache :hit})
                               {:opt-mir (:opt-mir cached-opt)
                                :verification (assoc (:verification-summary cached-opt)
                                                     :expected (:opt-mir cached-opt)
                                                     :candidate (:opt-mir cached-opt))})
                             (let [{:keys [opt-mir verification] :as res}
                                   (run-module-opt-mir! @opt-mir-plan* component mir mir-ver
                                                        (fn [next-stage]
                                                          (reset! stage next-stage)
                                                          (progress! {:component (:component-id component)
                                                                      :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :mir-optimization-verification opt-key
                                                   {:opt-mir opt-mir
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       llvm-result
                       (when (through-includes? through :llvm)
                         (let [{:keys [opt-mir] opt-mir-ver :verification} opt-mir-result
                               llvm-key (when stage-cache-dir
                                          (stage-cache-key cache-context-id component :llvm-verification source-sha256
                                                           [(:artifact-id core) (:status report) c7-sha effects-sha c8-sha c9-sha c10-sha c11-sha c13-sha b3-sha type-upstream-ids]))
                               cached-llvm (read-stage-cache stage-cache-dir component :llvm-verification llvm-key)]
                           (if cached-llvm
                             (let [clang-t0 (System/nanoTime)
                                   _ (reset! stage :llvm-ir-clang-verify)
                                   _ (progress! {:component (:component-id component) :stage :llvm-verification
                                                 :status :cached :cache :hit})
                                   clang-ver (verify-llvm-ir-with-clang! (:llvm cached-llvm))
                                   _ (progress! {:component (:component-id component) :stage :llvm-ir-clang-verify
                                                 :status (:status clang-ver)
                                                 :elapsed-ms (quot (- (System/nanoTime) clang-t0) 1000000)})]
                               {:llvm (:llvm cached-llvm)
                                :verification (assoc (:verification-summary cached-llvm)
                                                     :expected (:llvm cached-llvm)
                                                     :candidate (:llvm cached-llvm))
                                :clang-verification clang-ver})
                             (let [{:keys [llvm verification] :as res}
                                   (run-module-llvm! @llvm-plan* component opt-mir opt-mir-ver
                                                     (fn [next-stage]
                                                       (reset! stage next-stage)
                                                       (progress! {:component (:component-id component)
                                                                   :stage next-stage :status :started})))]
                               (write-stage-cache! stage-cache-dir component :llvm-verification llvm-key
                                                   {:llvm llvm
                                                    :verification-summary (dissoc verification :expected :candidate)})
                               res))))
                       elf-result
                       (when (through-includes? through :elf)
                         (let [{:keys [llvm] llvm-ver :verification} llvm-result
                               res (run-module-elf-and-b13! @b13-plan* component llvm llvm-ver effective-emit-dir
                                                            (fn [next-stage]
                                                              (reset! stage next-stage)
                                                              (progress! {:component (:component-id component)
                                                                          :stage next-stage :status :started})))]
                           (when (and archive-mode? effective-emit-dir)
                             (let [comp-name (name (:component-id component))]
                               (swap! emitted-objects conj
                                      {:component-id (:component-id component)
                                       :obj-file (io/file (str effective-emit-dir) comp-name (str comp-name ".o"))
                                       :function-count (count (get-in llvm-result [:llvm :function-order]))
                                       :object-sha256 (get-in res [:elf-record :object-sha256])})))
                           res))
                       meta-result
                       (when (through-includes? through :meta)
                         (let [selected-ids (into #{} (map :component-id) @closure)
                               meta-mod (build-sh21-meta-module component core elf-result source-sha256 (alength ^bytes bytes) selected-ids)
                               modules (swap! meta-modules conj meta-mod)
                               program-id (str "uniform:sh21-cohort:" source-revision)
                               res (run-cohort-meta-legality!
                                    @meta-plan* program-id modules effective-emit-dir (:component-id component)
                                    (fn [next-stage]
                                      (reset! stage next-stage)
                                      (progress! {:component (:component-id component)
                                                  :stage next-stage :status :started})))]
                           (reset! last-meta-result res)
                           res))
                       native-elf-result
                       (when (through-includes? through :native-elf)
                         (let [{:keys [opt-mir] opt-mir-ver :verification} opt-mir-result
                               res (run-module-native-datum-elf!
                                    @b3-native-plan* component core opt-mir opt-mir-ver effective-emit-dir native-fast-mode?
                                    (fn [next-stage]
                                      (reset! stage next-stage)
                                      (progress! {:component (:component-id component)
                                                  :stage next-stage :status :started})))]
                           (when native-elf-key
                             (write-stage-cache!
                              cache-dir component :native-datum-elf native-elf-key
                              {:elf-record (:elf-record res)
                               :function-count (:function-count res)
                               :def-count (:def-count res)
                               :object-b64 (:object-b64 res)}))
                           (when (and native-archive-mode? effective-emit-dir)
                             (swap! emitted-native-objects conj
                                    {:component-id (:component-id component)
                                     :obj-file (:obj-file res)
                                     :function-count (:function-count res)
                                     :def-count (:def-count res)
                                     :object-sha256 (get-in res [:elf-record :object-sha256])}))
                           res))]
                       ;; Future imports need authenticated products. Completed
                       ;; independent owners leave only their observation rows.
                       (swap! type-requests #(select-keys (assoc % module request)
                                                          remaining-imports))
                       (swap! completed conj (cond-> {:component-id (:component-id component)
                                                      :source-path (:source-path component)
                                                      :source-sha256 source-sha256
                                                      :status :accepted}
                                               elf-result
                                               (assoc :object-sha256 (get-in elf-result [:elf-record :object-sha256])
                                                      :object-bytes (get-in elf-result [:elf-record :object-byte-count]))
                                               native-elf-result
                                               (assoc :object-sha256 (get-in native-elf-result [:elf-record :object-sha256])
                                                      :object-bytes (get-in native-elf-result [:elf-record :object-byte-count])
                                                      :function-count (:function-count native-elf-result)
                                                      :def-count (:def-count native-elf-result)))))
                     (progress! {:component (:component-id component) :stage @stage :status :accepted
                                 :elapsed-ms (quot (- (System/nanoTime) component-started) 1000000)})
                     (recur later retained-resolution))))
                   (let [archive-res
                         (when archive-mode?
                           (emit-and-verify-native-runtime-and-archive!
                            @llvm-plan* @emitted-objects effective-emit-dir
                            (fn [next-stage]
                              (reset! stage next-stage)
                              (progress! {:component :runtime-abi
                                          :stage next-stage :status :started}))))
                         native-archive-res
                         (when native-archive-mode?
                           (emit-and-verify-native-datum-archive!
                            @b3-native-plan* @emitted-native-objects effective-emit-dir
                            (fn [next-stage]
                              (reset! stage next-stage)
                              (progress! {:component :native-datum-runtime
                                          :stage next-stage :status :started}))))]
                     (cond-> {:status :scoped-pass}
                       @last-meta-result
                       (assoc :meta-legality
                              (let [r (:result @last-meta-result)]
                                {:status (:status r)
                                 :module-count (:module-count r)
                                 :dependency-count (:dependency-count r)
                                 :hermetic (:hermetic r)
                                 :ambient-authority (:ambient-authority r)
                                 :acyclic (get-in r [:dependency-graph :acyclic])
                                 :module-order (:module-order r)}))
                       archive-res
                       (assoc :native-archive archive-res)
                       native-archive-res
                       (assoc :native-datum-archive native-archive-res)))))))))
           (catch OutOfMemoryError exception
             (classify-failure @current @stage exception))
           (catch StackOverflowError exception
             (classify-failure @current @stage exception))
           (catch Exception exception
             (classify-failure @current @stage exception))
           (finally
             (when temp-emit-dir
               (doseq [f (reverse (file-seq temp-emit-dir))]
                 (.delete f)))))
         observation-route (route @closure target-ids cache-dir through emit-dir)
         unchanged? (and (not @source-changed?)
                         (= @execution-inputs*
                            (execution-inputs root {:route observation-route}))
                         (= @frontend-host-input-id* (frontend-host-input-id root)))
         outcome (if unchanged?
                   outcome
                   {:status :blocked
                    :failure {:id "COMPILER-PROBE-INPUT-CHANGED" :kind :stale-evidence
                              :reason "Relevant source bytes changed during execution."}})]
     (merge {:source-revision source-revision
             :inputs @execution-inputs*
             :frontend-host-input-id @frontend-host-input-id*
             :route observation-route
             :input-id (digest {:inputs @execution-inputs*
                                :frontend-host-input-id @frontend-host-input-id*
                                :route observation-route})
             :completed @completed
             :subject @subject
             :position {:component (count @completed) :stage @stage}
             :terminal {:status (if (= :scoped-pass (:status outcome)) :passed :failed)
                        :exit (if (= :scoped-pass (:status outcome)) 0 1)}}
            outcome))))

(defn observe
  "Run the declared development route. Full source is never replaced by an
  extracted helper; stop at the first failed producer/consumer handoff."
  ([root]
   (observe-with-c7 root nil cohort nil :types nil))
  ([root {:keys [components cache-dir through emit-dir]}]
   (observe-with-c7 root nil (or (seq components) cohort) cache-dir (or through :types) emit-dir)))

(defn- replay-inputs [root paths]
  ;; Whole source trees cover dynamic loads and source selection in the seed.
  ;; The C7 engine is the only file that can change in this development loop.
  (let [root (io/file (canonical root "."))
        excluded-file (io/file root c7-source-path)]
    (mapv (fn [path]
            {:path path :sha256 (hash-input root path excluded-file)})
          (remove #{c7-source-path} paths))))

(defn- assert-replay-inputs! [root expected]
  (let [actual (try
                 (replay-inputs root (mapv :path expected))
                 (catch java.io.IOException exception
                   (throw (ex-info "A verified Core input could not be read. Restart the probe."
                                   {:id "C16-STALE" :reason :upstream-input-unavailable}
                                   exception))))
        changed (into [] (keep (fn [[before after]]
                                (when (not= before after) (:path before))))
                      (map vector expected actual))]
    (when (seq changed)
      (throw (ex-info "Verified Core inputs changed. Restart the probe."
                      {:id "C16-STALE" :reason :upstream-input-changed
                       :changed-inputs changed})))))

(defn- rerun-types [root inputs {:keys [component subject request]}]
  (let [started (System/nanoTime)
        stage (atom :replay-inputs)
        compiler (atom nil)
        outcome
        (try
          (assert-replay-inputs! root inputs)
          (reset! stage :c7-plan)
          (let [path (canonical root c7-source-path)
                source (Files/readAllBytes (.toPath (io/file path)))
                source-sha256 (sha256 source)]
            (reset! compiler {:source-sha256 source-sha256})
            (try
              (let [plan (compile-source-plan path (String. source "UTF-8"))
                    invoke (fn [function arguments]
                             (api 'p15-s23-stage2-runtime-execute-function
                                  {:engine :uniform-sh08-function-call-type-leaf :compiler-artifact-plan? true}
                                  plan function arguments))]
                (swap! compiler assoc :plan-id (:plan-id plan))
                (let [{:keys [typed]} (run-function-types! invoke request #(reset! stage %))]
                  {:status :scoped-pass
                   :typed-result-id (api 'p15-s23-c11-mir-digest (:artifact-id-request typed))}))
              (finally
                (assert-replay-inputs! root inputs)
                (when-not (= source-sha256 (input-sha256 root c7-source-path))
                  (throw (ex-info "C7 source changed during replay. Rerun the type checker."
                                  {:id "COMPILER-PROBE-INPUT-CHANGED" :reason :c7-source-changed}))))))
          (catch Exception exception
            (cond-> (classify-failure component @stage exception)
              (:changed-inputs (ex-data exception))
              (assoc-in [:failure :changed-inputs] (:changed-inputs (ex-data exception))))))]
    (merge {:mode :type-replay
            :subject (select-keys subject [:source-path :source-sha256 :core-artifact-id :core-verification])
            :upstream-input-id (digest inputs)
            :c7 @compiler
            :stage @stage
            :elapsed-ms (quot (- (System/nanoTime) started) 1000000)}
           outcome)))

(defn- type-replay-loop
  ([root]
   (type-replay-loop root cohort nil))
  ([root selected-ids]
   (type-replay-loop root selected-ids nil))
  ([root selected-ids cache-dir]
   (let [paths (vec (distinct (concat input-paths frontend-support-input-paths)))
         inputs (replay-inputs root paths)
         checkpoint (volatile! nil)
         observation (observe-with-c7 root #(vreset! checkpoint %) selected-ids cache-dir)
         covered? (fn [{:keys [path]}]
                    (some #(or (= % path) (str/starts-with? path (str % "/"))) paths))]
     (prn observation)
     (flush)
     (if (and @checkpoint
              (every? covered? (:inputs observation))
              (not= "COMPILER-PROBE-INPUT-CHANGED" (get-in observation [:failure :id])))
       (do
         (assert-replay-inputs! root inputs)
         (progress! {:mode :type-replay :status :ready
                     :source (get-in @checkpoint [:subject :source-path])
                     :command "rerun"})
         (loop [exit (get-in observation [:terminal :exit])]
           (if-let [line (read-line)]
             (if (= "rerun" line)
               (let [result (rerun-types root inputs @checkpoint)]
                 (prn result)
                 (flush)
                 (recur (if (= :scoped-pass (:status result)) 0 1)))
               (do
                 (progress! {:mode :type-replay :command "rerun" :status :unknown-command})
                 (recur exit)))
             exit)))
       (get-in observation [:terminal :exit])))))

(defn parse-arguments
  "Parse compiler-probe CLI arguments supporting --type-replay, --component <id>, --cache-dir <dir>, --emit-dir <dir>, and --through <stage>."
  [arguments]
  (let [valid-through (into (set (map name through-order)) ["native-elf" "native-archive"])]
    (loop [remaining (vec arguments)
           mode :observe
           components []
           cache-dir nil
           through nil
           emit-dir nil]
      (if-let [arg (first remaining)]
        (case arg
          "--type-replay"
          (recur (subvec remaining 1) :type-replay components cache-dir through emit-dir)

          "--component"
          (let [raw (second remaining)
                normalized (when (string? raw) (str/replace raw #"^:" ""))]
            (when (or (< (count remaining) 2) (str/blank? normalized))
              (throw (ex-info "compiler-probe --component requires a component id"
                              {:arguments arguments})))
            (recur (subvec remaining 2) mode (conj components (keyword normalized)) cache-dir through emit-dir))

          "--cache-dir"
          (let [raw (second remaining)]
            (when (or (< (count remaining) 2) (str/blank? raw))
              (throw (ex-info "compiler-probe --cache-dir requires a directory path"
                              {:arguments arguments})))
            (recur (subvec remaining 2) mode components raw through emit-dir))

          "--emit-dir"
          (let [raw (second remaining)]
            (when (or (< (count remaining) 2) (str/blank? raw))
              (throw (ex-info "compiler-probe --emit-dir requires a directory path"
                              {:arguments arguments})))
            (recur (subvec remaining 2) mode components cache-dir through raw))

          "--through"
          (let [raw (second remaining)
                normalized (when (string? raw) (str/replace raw #"^:" ""))]
            (when (or (< (count remaining) 2) (not (contains? valid-through normalized)))
              (throw (ex-info "compiler-probe --through requires one of types, effects, ownership, safety, mir, opt-mir, llvm, elf, meta, archive, native-elf, or native-archive"
                              {:arguments arguments :value raw})))
            (recur (subvec remaining 2) mode components cache-dir (keyword normalized) emit-dir))

          (throw (ex-info "compiler-probe accepts only --type-replay, --component <id>, --cache-dir <dir>, --emit-dir <dir>, and --through <stage>"
                          {:arguments arguments :unexpected arg})))
        (cond-> {:mode mode :components (not-empty components)}
          cache-dir (assoc :cache-dir cache-dir)
          through (assoc :through through)
          emit-dir (assoc :emit-dir emit-dir))))))

(defn -main [& arguments]
  (let [root (System/getProperty "user.dir")
        {:keys [mode components cache-dir through emit-dir]} (parse-arguments arguments)
        exit (case mode
               :observe (let [observation (observe root {:components components
                                                         :cache-dir cache-dir
                                                         :through through
                                                         :emit-dir emit-dir})]
                          (prn observation)
                          (flush)
                          (get-in observation [:terminal :exit]))
               :type-replay (type-replay-loop root components cache-dir))]
    (shutdown-agents)
    (System/exit exit)))
