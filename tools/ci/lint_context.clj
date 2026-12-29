(ns ci.lint-context
  "Non-evaluating lint views of the reviewed Bootstrap, checker, and facade resource loaders."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.security MessageDigest]
           [java.util.zip ZipFile]))

(def source-root "bootstrap/clojure/src/")
(def bootstrap (str source-root "uniform/bootstrap.clj"))
(def manifest (str source-root "uniform/bootstrap_impl/load_order.edn"))
(def semantic-mid-manifest (str source-root "uniform/bootstrap_impl/semantic_mid_order.edn"))
(def semantic-late-manifest (str source-root "uniform/bootstrap_impl/semantic_late_order.edn"))
(def loader (str source-root "uniform/bootstrap_impl/loader.clj"))
(def loader-sha "269cfdedf754e958ac513fb25642ca47fb7103dad6e208d4ba38927e9e9a9205")
(def reviewed-loader-shas
  #{"ac79eb7b09a0ad5cef2b67e92e8669e555ec26877caa50e2599a2b6ec200aee7"
    "3b399b57cc68325ea710d28454261f61ffa466ff7bc15bd37f8c1c1e9c0be56c"
    loader-sha})
(def facade (str source-root "uniform/authenticated_artifact_pipeline.clj"))
(def facade-prefix (str source-root "uniform/authenticated_artifact_pipeline/"))
(def facade-resources
  ["01-pipeline-schema-version" "02-clear-cache" "03-revalidate-payload"
   "04-envelope-valid" "05-run-pipeline"])
(def git-evidence (str source-root "uniform/tools/sh07_b51_git_evidence.clj"))
(def git-evidence-prefix (str source-root "uniform/tools/sh07_b51_git_evidence/"))
(def git-evidence-resources
  ["00-owned-source-fragments" "01-git-executable" "02-row-plan-prefix"
   "03-row-plan-suffix" "04-predicate-spec-vector"
   "05-evaluate-predicate-node" "06-exact-keys" "07-run-bounded-process"
   "08-cat-file-operation" "09-validate-source-object-proof"
   "10-build-source-descriptors" "11-build-a9-stage-result-e1"
   "12-mask-span-for-rhs" "13-build-normalized-mask-files"
   "14-fenced-edn-after" "15-reconstruct-pre-object-snapshot"
   "16-validate-pre-discharge-envelope" "17-validate-git-observation"
   "18-build-evidence-eligibility" "19-validate-runtime-lifecycle-ref"
   "20-validate-eligibility-object" "21-list-entry-names"
   "22-validate-runtime-identity-receipt" "23-cleanup-unpublished"])
(def checker (str source-root "uniform/tools/sh07_b51_attempt32_checker_identity.clj"))
(def checker-prefix (str source-root "uniform/tools/sh07_b51_attempt32_checker_identity/"))
(def checker-resources ["01-checker-specs" "02-source-product" "03-runtime-fingerprint"])
(def c2-pass-cache (str source-root "uniform/c2_pass_cache.clj"))
(def c2-pass-cache-prefix (str source-root "uniform/c2_pass_cache/"))
(def c2-pass-cache-resources
  ["foundation" "canonical_encode" "canonical_decode" "source_security"
   "source_snapshot" "key" "adapter_request"
   "requested_hit_binding" "adapter_projection"])
(def c2-pass-cache-historical-resources
  ["foundation" "canonical_encode" "canonical_decode" "source_security"
   "source_snapshot" "key" "directories" "store_handles" "secure_io"
   "locking" "lookup" "publication" "adapter_request"
   "requested_hit_binding" "adapter_projection"])
(def c2-pass-cache-nested-resources
  {"adapter_request" ["capacity_handoff"]})

(defn context-path? [path]
  (or (= bootstrap path) (str/starts-with? path (str source-root "uniform/bootstrap_impl/"))
      (= facade path) (str/starts-with? path facade-prefix)
      (= git-evidence path) (str/starts-with? path git-evidence-prefix)
      (= checker path) (str/starts-with? path checker-prefix)
      (= c2-pass-cache path) (str/starts-with? path c2-pass-cache-prefix)))

(defn whole-context-path? [path]
  (contains? #{bootstrap manifest semantic-mid-manifest semantic-late-manifest loader facade git-evidence checker c2-pass-cache} path))

(defn source-text! [path bytes]
  (let [text (String. ^bytes bytes java.nio.charset.StandardCharsets/UTF_8)]
    (when (re-find #"\r(?!\n)" text)
      (throw (ex-info "Unsupported lone CR in lint context source" {:path path})))
    text))

(defn- source-libspecs [spec]
  (let [spec (if (and (seq? spec) (= 'quote (first spec))) (second spec) spec)]
    (cond
      (symbol? spec) [[spec]]
      (vector? spec) [spec]
      (and (seq? spec) (symbol? (first spec)))
      (for [child (rest spec) expanded (source-libspecs child)]
        (assoc expanded 0 (symbol (str (first spec) "." (first expanded)))))
      :else (throw (ex-info "Unsupported lint source libspec" {:spec spec})))))

(defn- source-bind! [scope path value kind]
  (let [existing (get-in scope path)]
    (when (and (some? existing) (not= existing value))
      (throw (ex-info "Ambiguous lint source binding"
                      {:kind kind :path path :existing existing :incoming value})))
    (assoc-in scope path value)))

(defn- source-core-refers [options]
  (let [options (apply hash-map options)
        names (if-let [only (:only options)] only (keys (ns-publics 'clojure.core)))
        excluded (set (:exclude options)) renames (:rename options)]
    (reduce (fn [scope name]
              (if (contains? excluded name)
                scope
                (source-bind! scope [(get renames name name)]
                              (symbol "clojure.core" (str name)) :core-refer)))
            {} names)))

(defn- source-reader-defaults [namespace]
  {:namespace namespace :aliases {} :locals #{} :refers (source-core-refers [])
   :imports (into {} (map (fn [[name type]] [name (symbol (.getName ^Class type))])
                          clojure.lang.RT/DEFAULT_IMPORTS))})

(defn- source-reader-imports [scope specs]
  (reduce (fn [scope spec]
            (let [spec (if (and (seq? spec) (= 'quote (first spec))) (second spec) spec)
                  classes (if (symbol? spec) [spec]
                              (when (and (sequential? spec) (every? symbol? spec))
                                (map #(symbol (str (first spec) "." %)) (rest spec))))]
              (when-not (seq classes)
                (throw (ex-info "Unsupported lint source import" {:spec spec})))
              (reduce (fn [scope name]
                        (source-bind! scope
                                      [:imports (symbol (last (str/split (str name) #"\.")))]
                                      name :import))
                      scope classes)))
          scope specs))

(defn- source-declaration-operation [scope form]
  (let [head (when (seq? form) (first form))
        resolved-head (when (symbol? head)
                        ;; def is a compiler form, not a referred Var.
                        (cond (= 'def head) 'clojure.core/def
                              (namespace head)
                              (let [prefix (symbol (namespace head))]
                                (symbol (str (get (:aliases scope) prefix prefix)) (name head)))
                              :else
                              (when-not (contains? (:locals scope) head)
                                (get-in scope [:refers head]))))
        operation (when (and resolved-head (= "clojure.core" (namespace resolved-head)))
                    (symbol (name resolved-head)))]
    operation))

(defn- source-alias-pair! [form]
  (let [quoted-symbol (fn [value]
                        (when (and (or (identical? clojure.lang.PersistentList (class value))
                                       ;; The quote reader emits a native Cons
                                       ;; with a native one-element list tail.
                                       (and (identical? clojure.lang.Cons (class value))
                                            (identical? clojure.lang.PersistentList (class (.more ^clojure.lang.Cons value)))))
                                   (= 2 (count value))
                                   (identical? clojure.lang.Symbol (class (first value)))
                                   (= 'quote (first value))
                                   (identical? clojure.lang.Symbol (class (second value)))
                                   (nil? (namespace (second value))) (nil? (meta (second value))))
                          (second value)))
        pair (when (and (identical? clojure.lang.PersistentList (class form)) (= 3 (count form)))
               (mapv quoted-symbol (rest form)))]
    (when-not (and pair (every? some? pair))
      (throw (ex-info "Unsupported lint source alias declaration" {})))
    pair))

(defn- source-reader-scope [scope form]
  ;; Declarations are DATA. Never require a library or mutate a Namespace to
  ;; teach the reader aliases; baseline and current inputs have separate scopes.
  (let [operation (source-declaration-operation scope form)
        _ (when (contains? #{'refer 'use 'refer-clojure 'in-ns} operation)
            (throw (ex-info "Unsupported lint source scope declaration" {:operation operation})))
        scope (if (= 'alias operation)
                (let [[alias target] (source-alias-pair! form)
                      existing (get-in scope [:aliases alias])]
                  (when (or (contains? (:imports scope) alias)
                            (and existing (not= existing target)))
                    (throw (ex-info "Unsupported lint source alias conflict" {})))
                  (source-bind! scope [:aliases alias] target :alias)) scope)
        ns? (contains? #{'ns 'clojure.core/ns} operation)
        scope (if ns? (source-reader-defaults (second form)) scope)
        clauses (when ns? (filter seq? (drop 2 form)))
        _ (when (some #(= :use (first %)) clauses)
            (throw (ex-info "Unsupported lint source use declaration" {})))
        scope (if-let [refer (first (filter #(= :refer-clojure (first %)) clauses))]
                (assoc scope :refers (source-core-refers (rest refer))) scope)
        scope (source-reader-imports scope
                                     (if ns? (mapcat rest (filter #(= :import (first %)) clauses))
                                         (when (contains? #{'import 'clojure.core/import} operation) (rest form))))
        locals (cond (contains? #{'def 'defonce 'defn 'defn- 'defmacro} operation) [(second form)]
                     (= 'declare operation) (rest form))
        _ (when (some #(contains? (:imports scope) %) locals)
            (throw (ex-info "Unsupported lint source class shadowing" {:names locals})))
        scope (update scope :locals into (filter symbol? locals))
        specs (cond ns? (mapcat rest (filter #(and (seq? %) (= :require (first %))) (drop 2 form)))
                    (contains? #{'require 'clojure.core/require} operation) (rest form))]
    (reduce
     (fn [scope spec]
       (if (and (vector? spec) (symbol? (first spec)) (even? (count (rest spec))))
         (let [options (apply hash-map (rest spec)) alias (or (:as options) (:as-alias options))
               _ (when (= :all (:refer options))
                   (throw (ex-info "Unsupported lint source refer-all declaration" {:spec spec})))
               _ (when (some #(contains? (:imports scope) (get (:rename options) % %)) (:refer options))
                   (throw (ex-info "Unsupported lint source class shadowing" {:spec spec})))
               scope (if (symbol? alias)
                       (do
                         (when (contains? (:imports scope) alias)
                           (throw (ex-info "Unsupported lint source alias conflict" {:alias alias})))
                         (source-bind! scope [:aliases alias] (first spec) :require-alias))
                       scope)]
           (reduce (fn [scope name]
                     (source-bind! scope
                                   [:refers (get (:rename options) name name)]
                                   (symbol (str (first spec)) (str name))
                                   :require-refer))
                   scope (:refer options)))
         scope))
     scope (mapcat source-libspecs specs))))

(defn source-forms! [path bytes]
  (let [scope (atom (source-reader-defaults (ns-name *ns*)))
        refuse-tag (fn [tag _] (throw (ex-info "Unsupported source tag" {:tag tag :path path})))
        resolver (reify clojure.lang.LispReader$Resolver
                   (currentNS [_] (:namespace @scope))
                   (resolveAlias [_ alias] (get-in @scope [:aliases alias]))
                   (resolveClass [_ name]
                     (or (get-in @scope [:imports name])
                         (when (str/includes? (str name) ".") name)))
                   (resolveVar [_ name]
                     (if (contains? (:locals @scope) name)
                       (symbol (str (:namespace @scope)) (str name))
                       (get-in @scope [:refers name]))))]
    (binding [*read-eval* false *data-readers* {'inst #(refuse-tag 'inst %) 'uuid #(refuse-tag 'uuid %)}
              *default-data-reader-fn* refuse-tag *reader-resolver* resolver]
      (with-open [reader (clojure.lang.LineNumberingPushbackReader.
                          (java.io.StringReader. (source-text! path bytes)))]
        (let [eof (Object.)]
          (loop [forms []]
            (let [form (read {:eof eof} reader)]
              (if (identical? eof form) forms
                  (do (swap! scope source-reader-scope form)
                      (recur (conj forms form)))))))))))

(defn manifest! [bytes]
  (with-open [reader (java.io.PushbackReader.
                      (java.io.StringReader. (String. ^bytes bytes java.nio.charset.StandardCharsets/UTF_8)))]
    (let [eof (Object.) result (edn/read {:eof eof :readers {}} reader)]
      (when-not (and (vector? result) (seq result) (every? map? result)
                     (identical? eof (edn/read {:eof eof :readers {}} reader)))
        (throw (ex-info "Malformed or trailing Bootstrap load manifest" {})))
      result)))

;; The entrypoint forces the compiler delay after the manifest has loaded.
;; Lint that exact read in the same order, without evaluating the loader.
(def ^:private post-load-line "@p15-s23-stage2-plan-compiler-ops")
(def ^:private post-load-suffix #"\r?\n@p15-s23-stage2-plan-compiler-ops(?:\r?\n)?\z")

(defn bootstrap-shape! [bytes]
  (let [[header & tail] (source-forms! bootstrap bytes)
        after? (re-find post-load-suffix (source-text! bootstrap bytes))
        expected (cond-> '[(clojure.core/require 'uniform.bootstrap-impl.loader)
                           (uniform.bootstrap-impl.loader/load-components! "uniform/bootstrap_impl/load_order.edn")]
                   after? (conj '(clojure.core/deref p15-s23-stage2-plan-compiler-ops)))]
    (when-not (and (= '(ns uniform.bootstrap) (take 2 header)) (= expected tail))
      (throw (ex-info "Bootstrap entrypoint changed; unsupported lint assembly recipe" {})))))

(defn sha256 [bytes]
  (format "%064x" (java.math.BigInteger. 1 (.digest (MessageDigest/getInstance "SHA-256") bytes))))

(defn resource-path!
  ([resource] (resource-path! resource false))
  ([resource data-resource?]
   (when-not (and (string? resource) (str/starts-with? resource "uniform/bootstrap_impl/")
                  (or (str/ends-with? resource ".clj")
                      (and data-resource? (str/ends-with? resource ".edn")))
                  (every? #(not (#{"" "." ".."} %)) (str/split resource #"/"))
                  (not (str/includes? resource "\\")))
     (throw (ex-info "Unsupported Bootstrap resource path" {:resource resource})))
   (str source-root resource)))

(defn local-bytes! [path]
  (loop [file (io/file path)]
    (when file
      (when (java.nio.file.Files/isSymbolicLink (.toPath file))
        (throw (ex-info "Lint context cannot follow symbolic links" {:path path})))
      (recur (.getParentFile file))))
  (java.nio.file.Files/readAllBytes (.toPath (io/file path))))

(defn plan!
  ([read-bytes] (plan! read-bytes loader-sha))
  ([read-bytes expected-loader-sha]
   (let [loader-bytes (read-bytes loader)
         _ (when-not (= expected-loader-sha (sha256 loader-bytes))
             (throw (ex-info "Bootstrap loader changed; lint context requires independent review" {})))
         _ (bootstrap-shape! (read-bytes bootstrap))
         entries (manifest! (read-bytes manifest))
         paths (into [bootstrap]
                     (map #(resource-path! (:resource %) (:data-resource %)) entries))]
     (when-not (= (count paths) (count (distinct paths)))
       (throw (ex-info "Duplicate Bootstrap resource in lint context" {})))
     {:paths paths :inputs (into {} (for [path (conj paths loader manifest)
                                          :let [bytes (read-bytes path)
                                                _ (when (str/ends-with? path ".clj") (source-forms! path bytes))]]
                                      [path bytes]))})))

(defn facade-plan! [read-bytes]
  (let [entry (read-bytes facade)
        [header load-form :as forms] (source-forms! facade entry)
        expected (cons 'load (map #(str "/uniform/authenticated_artifact_pipeline/" %)
                                  facade-resources))
        paths (into [facade] (map #(str facade-prefix % ".clj") facade-resources))]
    (when-not (and (= 2 (count forms))
                   (= '(ns uniform.authenticated-artifact-pipeline) (take 2 header))
                   (= expected load-form))
      (throw (ex-info "Facade entrypoint changed; unsupported lint assembly recipe" {})))
    {:paths paths
     :namespace-by-path (zipmap paths (repeat 'uniform.authenticated-artifact-pipeline))
     :entrypoints #{facade}
     :inputs (into {facade entry}
                   (for [path (rest paths) :let [bytes (read-bytes path)
                                                 forms (source-forms! path bytes)]]
                     (do
                       (when (some #(and (seq? %) (#{'ns 'in-ns 'clojure.core/ns 'clojure.core/in-ns
                                                     'load 'clojure.core/load} (first %)))
                                   (tree-seq coll? seq forms))
                         (throw (ex-info "Unsupported namespace/load change in facade fragment" {:path path})))
                       [path bytes])))}))

(defn git-evidence-plan! [read-bytes]
  (let [entry (read-bytes git-evidence)
        [header load-form :as forms] (source-forms! git-evidence entry)
        expected (cons 'load (map #(str "/uniform/tools/sh07_b51_git_evidence/" %)
                                  git-evidence-resources))
        paths (into [git-evidence] (map #(str git-evidence-prefix % ".clj")
                                        git-evidence-resources))]
    (when-not (and (= 2 (count forms))
                   (= '(ns uniform.tools.sh07-b51-git-evidence) (take 2 header))
                   (= expected load-form))
      (throw (ex-info "Git-evidence entrypoint changed; unsupported lint assembly recipe" {})))
    {:paths paths
     :namespace-by-path (zipmap paths (repeat 'uniform.tools.sh07-b51-git-evidence))
     :entrypoints #{git-evidence}
     :inputs (into {git-evidence entry}
                   (for [path (rest paths) :let [bytes (read-bytes path)
                                                 forms (source-forms! path bytes)]]
                     (do
                       (when (some #(and (seq? %) (#{'ns 'in-ns 'clojure.core/ns 'clojure.core/in-ns
                                                     'load 'clojure.core/load} (first %)))
                                   (tree-seq coll? seq forms))
                         (throw (ex-info "Unsupported namespace/load change in Git-evidence fragment"
                                         {:path path})))
                       [path bytes])))}))

(defn checker-plan! [read-bytes]
  (let [entry (read-bytes checker)
        [header load-form :as forms] (source-forms! checker entry)
        expected (cons 'load (map #(str "/uniform/tools/sh07_b51_attempt32_checker_identity/" %)
                                  checker-resources))
        paths (into [checker] (map #(str checker-prefix % ".clj") checker-resources))]
    (when-not (and (= 2 (count forms))
                   (= '(ns uniform.tools.sh07-b51-attempt32-checker-identity) (take 2 header))
                   (= expected load-form))
      (throw (ex-info "Checker entrypoint changed; unsupported lint assembly recipe" {})))
    {:paths paths
     :namespace-by-path (zipmap paths (repeat 'uniform.tools.sh07-b51-attempt32-checker-identity))
     :entrypoints #{checker}
     :inputs (into {checker entry}
                   (for [path (rest paths) :let [bytes (read-bytes path)
                                                 forms (source-forms! path bytes)]]
                     (do
                       (when (some #(and (seq? %) (#{'ns 'in-ns 'clojure.core/ns 'clojure.core/in-ns
                                                     'load 'clojure.core/load} (first %)))
                                   (tree-seq coll? seq forms))
                         (throw (ex-info "Unsupported namespace/load change in checker fragment" {:path path})))
                       [path bytes])))}))

(defn- c2-pass-cache-resources-for!
  [loads]
  (or (some (fn [resources]
              (when (= loads
                       (mapv #(list 'load (str "/uniform/c2_pass_cache/" %))
                             resources))
                resources))
            [c2-pass-cache-resources c2-pass-cache-historical-resources])
      (throw (ex-info "C2 pass-cache entrypoint changed; unsupported lint assembly recipe"
                      {:loads loads
                       :accepted
                       (mapv #(mapv (fn [resource]
                                      (list 'load
                                            (str "/uniform/c2_pass_cache/" resource)))
                                    %)
                             [c2-pass-cache-resources
                              c2-pass-cache-historical-resources])}))))

(defn c2-pass-cache-plan! [read-bytes]
  (let [entry (read-bytes c2-pass-cache)
        [header & tail] (source-forms! c2-pass-cache entry)
        _ (when-not (= '(ns uniform.c2-pass-cache) (take 2 header))
            (throw (ex-info "C2 pass-cache entrypoint changed; unsupported lint assembly recipe" {})))
        resource-names (c2-pass-cache-resources-for! (vec tail))
        resources (vec (mapcat #(concat (get c2-pass-cache-nested-resources % []) [%])
                               resource-names))
        paths (into [c2-pass-cache]
                    (map #(str c2-pass-cache-prefix % ".clj") resources))
        resource-paths (zipmap resources (rest paths))]
    {:paths paths
     :namespace-by-path (zipmap paths (repeat 'uniform.c2-pass-cache))
     :entrypoints #{c2-pass-cache}
     :inputs (into {c2-pass-cache entry}
                   (for [resource resources
                         :let [path (get resource-paths resource)
                               bytes (read-bytes path)
                               forms (source-forms! path bytes)
                               forms-tree (tree-seq coll? seq forms)
                               loads (filter #(and (seq? %)
                                                   (contains? #{'load 'clojure.core/load
                                                                'load-file 'clojure.core/load-file}
                                                              (first %)))
                                             forms-tree)
                               namespace-change? (some #(and (seq? %)
                                                             (#{'ns 'in-ns 'clojure.core/ns
                                                                'clojure.core/in-ns}
                                                              (first %)))
                                                       forms-tree)
                               expected-loads (map #(list 'load
                                                          (str "/uniform/c2_pass_cache/" %))
                                                   (get c2-pass-cache-nested-resources resource []))]]
                     (do
                       (when (or namespace-change?
                                 (not= (vec loads) (vec expected-loads)))
                         (throw (ex-info "Unsupported namespace/load change in C2 pass-cache fragment"
                                         {:path path :loads (vec loads)
                                          :namespace-change? (boolean namespace-change?)})))
                       [path bytes])))}))

(defn selected-plan!
  ([read-bytes selected] (selected-plan! read-bytes selected loader-sha))
  ([read-bytes selected expected-loader-sha]
   (let [bootstrap? (some #(or (= bootstrap %) (str/starts-with? % (str source-root "uniform/bootstrap_impl/"))) selected)
         facade? (some #(or (= facade %) (str/starts-with? % facade-prefix)) selected)
         git-evidence? (some #(or (= git-evidence %) (str/starts-with? % git-evidence-prefix)) selected)
         checker? (some #(or (= checker %) (str/starts-with? % checker-prefix)) selected)
         c2-pass-cache? (some #(or (= c2-pass-cache %) (str/starts-with? % c2-pass-cache-prefix)) selected)
         plans (cond-> []
                 bootstrap? (conj (plan! read-bytes expected-loader-sha))
                 facade? (conj (facade-plan! read-bytes))
                 git-evidence? (conj (git-evidence-plan! read-bytes))
                 checker? (conj (checker-plan! read-bytes))
                 c2-pass-cache? (conj (c2-pass-cache-plan! read-bytes)))
         combined {:paths (vec (mapcat :paths plans))
                   :inputs (apply merge (map :inputs plans))
                   :namespace-by-path (apply merge (map :namespace-by-path plans))
                   :entrypoints (into #{bootstrap} (mapcat :entrypoints plans))}]
     ;; Companion manifests are EDN data, linted separately from source forms.
     (doseq [path selected :when (and (context-path? path) (not (#{loader manifest semantic-mid-manifest semantic-late-manifest} path)))]
       (when-not (some #{path} (:paths combined))
         (throw (ex-info "Changed fragment is absent from lint context" {:path path}))))
     combined)))

(defn assemble! [directory {:keys [paths inputs namespace-by-path entrypoints]}]
  (let [target (io/file directory "uniform/bootstrap.clj")
        post-load (atom nil)
        spans (atom [])
        row (atom 1)]
    (io/make-parents target)
    (with-open [writer (io/writer target)]
      (doseq [path paths :when (str/ends-with? path ".clj")]
        (when-not (contains? (or entrypoints #{bootstrap}) path)
          ;; load-component! binds *ns* afresh for EVERY resource.
          (.write writer (str "(in-ns '" (get namespace-by-path path 'uniform.bootstrap) ")\n"))
          (swap! row inc))
        (let [source (source-text! path (get inputs path))
              suffix (when (= bootstrap path) (re-find post-load-suffix source))
              text (if suffix (subs source 0 (- (count source) (count suffix))) source)
              lines (str/split text #"\r?\n" -1)
              start @row]
          (when suffix (reset! post-load (count lines)))
          (.write writer text)
          (.write writer "\n")
          (swap! row + (count lines))
          (swap! spans conj {:path path :start start :end @row :lines lines})))
      (when-let [offset @post-load]
        (.write writer "(in-ns 'uniform.bootstrap)\n")
        (.write writer (str post-load-line "\n"))
        (swap! spans conj {:path bootstrap :start (inc @row) :end (+ @row 2)
                           :source-offset offset :lines [post-load-line]})))
    (let [result {:file (.getPath target)
                  :sha256 (sha256 (java.nio.file.Files/readAllBytes (.toPath target))) :spans @spans
                  :inputs (into (sorted-map) (for [[path bytes] inputs]
                                               [path {:sha256 (sha256 bytes) :bytes (alength ^bytes bytes)}]))}]
      (spit (io/file directory "source-map.edn") (str (pr-str result) "\n"))
      result)))

(defn remap! [{:keys [spans]} finding]
  (let [{:keys [row end-row col end-col]} finding
        span (some #(when (and (pos-int? row) (<= (:start %) row) (< row (:end %))) %) spans)]
    (when-not (and span (every? pos-int? [row end-row col end-col])
                   (<= row end-row) (< end-row (:end span))
                   (or (< row end-row) (<= col end-col))
                   (<= col (inc (count (nth (:lines span) (- row (:start span))))))
                   (<= end-col (inc (count (nth (:lines span) (- end-row (:start span)))))))
      (throw (ex-info "Lint finding has no exact single-source context span" {:finding finding})))
    (assoc finding :filename (:path span)
           :row (+ 1 (:source-offset span 0) (- row (:start span)))
           :end-row (+ 1 (:source-offset span 0) (- end-row (:start span))))))

(defn archived-plan!
  ([archive inventory] (archived-plan! archive inventory [bootstrap]))
  ([archive inventory selected]
   (let [modes (into {} (for [entry (remove str/blank? (str/split (slurp inventory) #"\u0000"))
                              :let [[header path] (str/split entry #"\t" 2)]]
                          [path (first (str/split header #" "))]))
         selected (vec (distinct
                        (concat
                         (when (some #(or (= bootstrap %)
                                          (str/starts-with? % (str source-root "uniform/bootstrap_impl/")))
                                     selected)
                           [bootstrap])
                         (when (some #(or (= facade %)
                                          (str/starts-with? % facade-prefix))
                                     selected)
                           [facade])
                         (when (some #(or (= checker %)
                                          (str/starts-with? % checker-prefix))
                                     selected)
                           [checker])
                         (when (some #(or (= c2-pass-cache %)
                                          (str/starts-with? % c2-pass-cache-prefix))
                                     selected)
                           [c2-pass-cache])
                         (filter #(contains? modes %) selected))))]
     (with-open [zip (ZipFile. (io/file archive))]
       (let [read-archived (fn [path]
                             (when-not (#{"100644" "100755"} (get modes path))
                               (throw (ex-info "Missing or nonregular base context source" {:path path})))
                             (let [entry (.getEntry zip path)]
                               (when-not entry (throw (ex-info "Missing archived context source" {:path path})))
                               (with-open [input (.getInputStream zip entry)] (.readAllBytes input))))
             archived-loader-sha (sha256 (read-archived loader))]
         (when-not (contains? reviewed-loader-shas archived-loader-sha)
           (throw (ex-info "Bootstrap loader changed; lint context requires independent review"
                           {:loader-sha archived-loader-sha})))
         (selected-plan! read-archived selected archived-loader-sha))))))

(defn- core-operation [value]
  (when (and (symbol? value) (contains? #{nil "clojure.core"} (namespace value)))
    (symbol (name value))))

(defn- require-spec
  ([value] (require-spec value false))
  ([value reader-alias?]
   (let [spec (if (and (seq? value) (= 'quote (core-operation (first value))))
                (second value)
                value)]
     (when (and (vector? spec) (symbol? (first spec))
                (even? (count (rest spec))))
       (let [options (apply hash-map (rest spec))]
         (when (or reader-alias? (not (contains? options :as-alias)))
           {:namespace (first spec)
            :alias (or (:as options)
                       (when reader-alias? (:as-alias options)))}))))))

(defn- require-specs [value]
  (keep require-spec (source-libspecs value)))

(declare ^:private call-references)

(defn- binding-references [bindings locals aliases]
  ;; The compiler's data-only expansion puts used :or defaults in executable
  ;; initializers and leaves unused defaults/binding syntax out of the walk.
  (loop [pairs (partition 2 (clojure.core/destructure bindings)) locals locals calls []]
    (if-let [[name expression] (first pairs)]
      (recur (next pairs) (conj locals name)
             (into calls (call-references expression locals aliases)))
      {:locals locals :calls calls})))

(defn- function-references [tail locals aliases]
  (let [[locals tail] (if (symbol? (first tail)) [(conj locals (first tail)) (rest tail)] [locals tail])
        tail (drop-while #(or (string? %) (map? %)) tail)
        arities (if (vector? (first tail)) [tail] tail)]
    (mapcat (fn [[parameters & body]]
              (when (vector? parameters)
                ;; Simple parameters are all bound before the function's
                ;; sequential destructuring let, including later parameters.
                (let [locals (into locals (remove #{'&} (filter symbol? parameters)))
                      patterns (remove symbol? parameters)
                      {:keys [locals calls]} (binding-references (vec (mapcat #(vector % nil) patterns)) locals aliases)]
                  (concat calls (mapcat #(call-references % locals aliases) body))))) arities)))

(defn- call-references
  ([form] (call-references form #{} {}))
  ([form locals aliases]
   (let [head (when (seq? form) (first form))
         qualified-head (if (and (symbol? head) (namespace head)
                                 (= 'clojure.core (get aliases (symbol (namespace head)))))
                          (symbol "clojure.core" (name head)) head)
         core (core-operation qualified-head)
         operation (when-not (and (symbol? head) (nil? (namespace head))
                                  (contains? locals head) (not (#{'quote 'var} core))) core)
         walk #(call-references % locals aliases)]
     (cond
       (#{'quote 'var 'comment} operation) []
       (= 'case operation)
       (let [clauses (drop 2 form)]
         (concat (walk (second form))
                 (mapcat walk (map second (partition 2 clauses)))
                 (when (odd? (count clauses)) (walk (last clauses)))))
       (#{'let 'let* 'loop 'loop* 'with-open 'with-local-vars} operation)
       (let [{:keys [locals calls]} (binding-references (second form) locals aliases)]
         (concat calls (mapcat #(call-references % locals aliases) (drop 2 form))))
       (#{'fn 'fn*} operation) (function-references (rest form) locals aliases)
       (#{'defn 'defn- 'defmacro} operation) (function-references (drop 2 form) locals aliases)
       (= 'letfn operation)
       (let [functions (second form) locals (into locals (map first functions))]
         (concat (mapcat #(function-references (rest %) locals aliases) functions)
                 (mapcat #(call-references % locals aliases) (drop 2 form))))
       (#{'if-let 'if-some 'when-let 'when-some} operation)
       (let [body (drop 2 form)
             {bound :locals calls :calls} (binding-references (second form) locals aliases)]
         (concat calls
                 (if (#{'if-let 'if-some} operation)
                   (concat (call-references (first body) bound aliases) (walk (second body)))
                   (mapcat #(call-references % bound aliases) body))))
       (= 'catch operation)
       (mapcat #(call-references % (conj locals (nth form 2)) aliases) (drop 3 form))
       ;; Unknown core macros may contain data/bindings. Retain warnings rather
       ;; than invent executable positions for an unsupported expansion.
       (and operation (:macro (meta (ns-resolve 'clojure.core operation)))
            (not (#{'when 'when-not 'if-not 'and 'or 'cond 'condp 'assert 'lazy-seq
                    'binding 'dosync 'locking 'with-redefs 'with-local-vars} operation))) []
       :else
       (concat
        (when (and (seq? form) (seq? head) (= 'var (core-operation (first head))) (= 2 (count head)))
          (let [reference (second head)]
            (when (and (symbol? reference) (namespace reference))
              [{:reference reference :row (:line (meta form)) :col (:column (meta form))}])))
        (when (coll? form) (mapcat walk form)))))))

(defn private-var-usages
  "Non-evaluating, source-backed direct Var call edges in the actual lint inputs.
  Each group has the same namespace lifetime as one linter/context input."
  [groups]
  (let [definitions (atom []) calls (atom [])]
    (doseq [{:keys [paths inputs namespace-by-path]} groups]
      (let [scopes (atom {})]
        (doseq [path paths :let [bytes (get inputs path) digest (sha256 bytes)]
                :when (str/ends-with? path ".clj")]
          (loop [forms (source-forms! path bytes)
                 current-ns (get namespace-by-path path 'uniform.bootstrap)
                 reader-scope (source-reader-defaults (ns-name *ns*))]
            (when-let [form (first forms)]
              (let [operation (source-declaration-operation reader-scope form)
                    next-reader-scope (source-reader-scope reader-scope form)
                    current-ns (if (= 'ns operation) (second form) current-ns)
                    specs (cond (= 'ns operation) (mapcat rest (filter #(and (seq? %) (= :require (first %))) (drop 2 form)))
                                (= 'require operation) (rest form))]
                (when (= 'ns operation) (swap! scopes assoc current-ns {:aliases {} :required {} :defined #{}}))
                (doseq [{target :namespace alias :alias} (mapcat require-specs specs)]
                  (swap! scopes assoc-in [current-ns :required target]
                         {:namespace target :alias alias :path path :row (:line (meta form)) :sha256 digest})
                  (when alias (swap! scopes assoc-in [current-ns :aliases alias] target)))
                (when (= 'alias operation)
                  (let [[alias target] (source-alias-pair! form)]
                    (swap! scopes assoc-in [current-ns :aliases alias] target)))
                (when (and (#{'def 'defonce 'defn 'defn- 'defmacro} operation) (symbol? (second form)))
                  (swap! scopes update-in [current-ns :defined] (fnil conj #{}) (second form)))
                (let [{:keys [aliases required defined]} (get @scopes current-ns)]
                  (when (and (#{'defn 'defn-} operation) (symbol? (second form))
                             (or (= 'defn- operation) (:private (meta (second form)))))
                    (swap! definitions conj {:namespace current-ns :name (second form)
                                             :path path :row (:line (meta form)) :sha256 digest}))
                  (doseq [{:keys [reference row col]} (call-references form (or defined #{}) aliases)
                          :let [prefix (symbol (namespace reference)) target (get aliases prefix prefix)]
                          :when (and (contains? required target) (not= current-ns target)
                                     (every? pos-int? [row col]))]
                    (swap! calls conj {:namespace target :name (symbol (name reference))
                                       :caller-namespace current-ns :path path :row row :col col
                                       :reference reference :alias (when (contains? aliases prefix) prefix)
                                       :require (get required target)
                                       :sha256 digest})))
                (recur (next forms) current-ns next-reader-scope)))))))
    (let [by-name (group-by (juxt :namespace :name) @definitions)]
      (vec (for [[key definitions] by-name :when (= 1 (count definitions))
                 :let [callers (filterv #(= key ((juxt :namespace :name) %)) @calls)]
                 :when (seq callers)]
             {:definition (first definitions) :callers callers})))))

(defn resolve-private-usages [findings usages]
  (reduce (fn [result finding]
            (if-let [usage (when (and (= :unused-private-var (:type finding)) (= :warning (:level finding)))
                             (some (fn [{:keys [definition] :as usage}]
                                     (when (and (= (:path definition) (:filename finding))
                                                (= (:row definition) (:row finding))
                                                (= (str "Unused private var " (:namespace definition) "/" (:name definition))
                                                   (:message finding))) usage)) usages))]
              (update result :resolved conj (assoc usage :finding finding))
              (update result :findings conj finding)))
          {:findings [] :resolved []} findings))
