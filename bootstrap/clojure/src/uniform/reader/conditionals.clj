(ns uniform.reader.conditionals
  "Seed transport between the complete C2 occurrence graph and the Uniform
   selector and projection owners. The source bytes are never rewritten."
  (:require [uniform.diagnostics :as diagnostics]
            [uniform.digest :as digest]
            [uniform.reader :as reader]
            [uniform.reader.grammar :as grammar]
            [uniform.source-unit :as source-unit])
  (:import [java.nio.charset StandardCharsets]))

(def ^:private ^:dynamic *destination* nil)
(def ^:private ^:dynamic *subject* nil)
(def ^:private ^:dynamic *matrix* [])
(def ^:private ^:dynamic *receipt-index* nil)
(def ^:private ^:dynamic *request* nil)

(defn destination [] *destination*)
(defn destinations [] *matrix*)

(defn- source-key [path]
  (when (string? path)
    (try (.getCanonicalPath (java.io.File. ^String path))
         (catch java.io.IOException _ nil))))

(defn current-request? [path]
  (and (or *subject* *request*)
       (= (source-key path) (or *subject* (:path *request*)))))

(defn requested-target-for
  "Return the target of a scoped backend request or explicit build. This
   does not depend on a reader receipt or the presence of any dispatch."
  [path]
  (when (or *subject* *request*)
    (let [key (source-key path)]
      (or (when (= key *subject*) (:target *destination*))
          (when (= key (:path *request*)) (:target *request*))))))

(defn destination-for
  "A compiler support module read during a cross-build has its own target."
  [path]
  (cond
    *destination* (when (or (nil? *subject*) (= (source-key path) *subject*))
                    *destination*)
    (and *request* *receipt-index* (= (source-key path) (:path *request*)))
    (let [descriptor (get-in @*receipt-index* [(:path *request*) :selection :descriptor])]
      (when (or (nil? (:target *request*)) (= (:target *request*) (:target descriptor)))
        descriptor))))

(defn with-request
  "Scope a local command to its input. Defer inference until the reader sees
   an actual dispatch, so ordinary inputs keep their original policy route."
  [path target thunk]
  (if-let [key (source-key path)]
    (let [requested (or target (when (= key (:path *request*)) (:target *request*)))
          request {:path key :target requested}
          locked (when (or (nil? *subject*) (= key *subject*)) *destination*)]
      (when (and requested locked (not= requested (:target locked)))
        (diagnostics/fail! "RC-TARGET" "Requested target differs from the build destination."
                           {:source-span {:source path} :stage :target-selection
                            :facts {:requested-target requested :descriptor locked}}))
      ;; Only an enclosing build or the same command may lend its receipts.
      ;; A sibling request can change targets or omit a target altogether.
      (binding [*request* request
                *receipt-index* (if (and *receipt-index* (or locked (= request *request*)))
                                  *receipt-index* (atom {}))]
        (grammar/with-scope thunk)))
    (thunk)))

;; The plan builder reads its R1 source through the same reader. Load the
;; stage2 bridge only on the R2 path, after the seed is initialized.
(defn- registry []
  (binding [*destination* nil] ((requiring-resolve 'uniform.reader.selectors/registry))))
(defn identities []
  (binding [*destination* nil] ((requiring-resolve 'uniform.reader.selectors/identities))))
(defn- select! [function args]
  (binding [*destination* nil]
    ((requiring-resolve 'uniform.reader.selectors/invoke!) function args)))
(defn- project! [function args]
  (binding [*destination* nil]
    ((requiring-resolve 'uniform.reader.selectors/project!) function args)))

(defn- require-accepted! [result span facts]
  (when-not (= :accepted (:status result))
    (diagnostics/fail! (or (:id result) "RC-DESCRIPTOR")
                       (or (:message result) "Invalid reader conditional")
                       {:source-span span :stage :read-source
                        :facts (merge facts (dissoc result :status :message :id))}))
  result)

(defn validate-destination!
  "Return a canonical destination. Reproducible builds cannot infer fields."
  [descriptor mode]
  (:descriptor
   (require-accepted!
    (select! 'rc-descriptor-validate [descriptor (registry) mode])
    nil {:descriptor descriptor :mode mode})))

(defn supports-release?
  "Compare a concrete destination version with an emitter's minimum release
   using the same decimal ordering as reader selectors."
  [version minimum]
  (let [result (select! 'rc-version-compare [version (str minimum) :decimal])]
    (and (= :accepted (:status result))
         (not (neg? (:comparison result))))))

(defn with-destination
  "Run under one validated destination and restore the prior target on exit."
  ([descriptor thunk] (with-destination nil descriptor thunk))
  ([source-path descriptor thunk]
   (let [validated (validate-destination! descriptor :local)
         requested (when source-path (requested-target-for source-path))
         bound (when source-path (destination-for source-path))]
     (when (or (and requested (not= requested (:target validated)))
               (and bound (not= bound validated)))
       (diagnostics/fail!
        (if (not= (or requested (:target bound)) (:target validated))
          "RC-TARGET" "RC-DESCRIPTOR")
        "An active C2 view must use the destination of its enclosing request."
        {:stage :target-selection :source-span {:source source-path}
         :facts {:requested-target requested :descriptor bound :replay-descriptor validated}}))
     (binding [*destination* validated
               *subject* nil *matrix* [] *request* nil
               *receipt-index* (or *receipt-index* (atom {}))]
       (grammar/with-scope thunk)))))

(defn with-build
  "The first descriptor is the requested product. The remaining descriptors
   are independently checked configurations of the same source."
  [source-path descriptors mode thunk]
  (when-not (and (source-key source-path) (vector? descriptors) (seq descriptors))
    (diagnostics/fail! "RC-DESCRIPTOR" "Supply a nonempty vector of destinations." {}))
  (let [matrix (mapv #(validate-destination! % mode) descriptors)]
    (when-not (= (count matrix) (count (set matrix)))
      (diagnostics/fail! "RC-DESCRIPTOR" "Duplicate normalized build destination." {}))
    (binding [*destination* (first matrix) *matrix* matrix *subject* (source-key source-path)
              *request* nil *receipt-index* (atom {})]
      (grammar/with-scope thunk))))

(defn local-destination
  "Local JVM, native and C destinations inherit recognized machine facts.
   The checked JS producer targets Node 20 without assuming a destination OS."
  [target]
  (let [os (System/getProperty "os.name")
        system (cond (= os "Mac OS X") :macos
                     (= os "Linux") :linux
                     (.startsWith os "Windows") :windows)
        arch (case (System/getProperty "os.arch")
               ("aarch64" "arm64") :arm64
               ("amd64" "x86_64") :x86-64
               nil)
        host (cond-> {}
               system (assoc system (re-find #"^[0-9]+(?:\.[0-9]+)*"
                                             (System/getProperty "os.version")))
               arch (assoc arch nil))]
    {:schema-version 1 :registry "uniform.platforms/1" :locked? false
     :target target
     :platforms
     (case target
       :jvm (assoc host :jvm (re-find #"^[0-9]+(?:\.[0-9]+)*"
                                      (System/getProperty "java.version")))
       (:native :c) (assoc host target nil)
       :js-ts {:js-ts nil :node "20"}
       {target nil})}))

(defn node20-destination?
  "Both current JavaScript routes require a normalized Node 20 destination.
   A locked target version is independent of the executable used for checks."
  [descriptor]
  (let [version (get-in descriptor [:platforms :node])]
    (and (= :js-ts (:target descriptor))
         (string? version)
         ;; A possessive repetition keeps the matcher stack bounded for
         ;; arbitrarily many version components.
         (boolean (re-matches #"20(?:\.[0-9]+)*+" version)))))

(defn require-host-c-target!
  "The existing hosted C producer invokes a native compiler. It may lower
   selected source for another system but cannot publish its executable."
  [path descriptor]
  (when (= :c (:target descriptor))
    (let [host (get (local-destination :jvm) :platforms)
          requested (:platforms descriptor)
          dimensions (select-keys requested [:linux :macos :windows :arm64 :x86-64])]
      (when-not (every? #(contains? host %) (keys dimensions))
        (diagnostics/fail!
         "RC-UNSUPPORTED"
         "Hosted C can emit source for this destination but has no cross-linker."
         {:stage :target-selection :source-span {:source path}
          :facts {:descriptor descriptor :host-platforms (dissoc host :jvm)}})))))

(defn with-receipts [thunk]
  (if *receipt-index* (thunk)
      (binding [*receipt-index* (atom {})] (grammar/with-scope thunk))))

(defn with-fresh-receipts [thunk]
  (binding [*receipt-index* (atom {})] (grammar/with-scope thunk)))

(defn selection-key [receipt]
  (-> (select-keys receipt [:source-hash :descriptor :owner-identities :declared-targets
                            :portable? :selected-occurrences :decisions])
      (update :decisions #(mapv (fn [choice] (dissoc choice :span)) %))))

(defn- remember-selection!
  "Remember the full authenticated C2 receipt when the later seed plan reads
   the same source again. Never carry it to a different snapshot or target."
  [path receipt first-form]
  (when *receipt-index*
    (swap! *receipt-index* update (source-key path)
           (fn [{previous :selection}]
             ;; Keep this invocation's projected header outside the serializable
             ;; receipt. Module analysis receives forms, not the source bytes.
             {:header (when (and (seq? first-form) (= 'ns (first first-form)))
                        first-form)
              :selection (if (and (:identity previous) (nil? (:identity receipt))
                                  (= (selection-key receipt) (selection-key previous)))
                           previous
                           receipt)})))
  receipt)

(defn record-selection!
  "Complete an existing selection with authenticated C2 identity fields.
   A C2 replay can never create, replace or repoint an authority receipt."
  [path receipt]
  (when *receipt-index*
    (swap! *receipt-index* update-in [(source-key path) :selection]
           (fn [selection]
             (when-not (and selection
                            (= (selection-key selection) (selection-key receipt))
                            (every? #(string? (get receipt %))
                                    [:identity :source-artifact-id :selected-projection-id]))
               (diagnostics/fail!
                "RC-DESCRIPTOR" "Cannot bind C2 identities without the same reader selection."
                {:stage :read-source :source-span {:source path}}))
             (merge selection (select-keys receipt
                                           [:identity :source-artifact-id
                                            :selected-projection-id])))))
  receipt)

(defn receipt-for [path text]
  (when *receipt-index*
    (let [receipt (get-in @*receipt-index* [(source-key path) :selection])]
      (when (and receipt (= (:source-hash receipt) (str "sha256:" (digest/sha256-hex text))))
        receipt))))

(defn selected-destination-for
  "Module analysis may consume a destination only after actual R2 selection.
   Supplying a descriptor never changes the authority of ordinary R1 source."
  ([path]
   (when *receipt-index*
     (let [selection (get-in @*receipt-index* [(source-key path) :selection])
           descriptor (:descriptor selection)]
       (when (and (= :r2 (:reader-revision selection))
                  (= descriptor (destination-for path)))
         descriptor))))
  ([path header]
   (when-let [descriptor (selected-destination-for path)]
     (when-not (= header (get-in @*receipt-index* [(source-key path) :header]))
       (diagnostics/fail!
        "RC-AUTHORITY" "Module analysis must use the selected namespace header."
        {:stage :check-module :source-span {:source path :form-index 0}
         :facts {:descriptor descriptor}}))
     descriptor)))

(def ^:private dispatch-kinds #{:reader-conditional :reader-splice})

(defn- occurrence-graph [form-tree]
  (into {}
        (map (fn [{:keys [form-id children kind abbrev value]}]
               [form-id (cond-> {:kind kind :children children :abbrev abbrev
                                 :scalar (when (#{:keyword :symbol} kind) value)}
                          (= :ratio kind)
                          (assoc :deferred-ratio? (= :uniform/deferred-ratio-literal
                                                     (:artifact value))))]))
        form-tree))

(defn- selector-datum [nodes id]
  ;; A quoted value, metadata wrapper or tag may have a keyword as its host
  ;; value. Only literal occurrences belong to the selector grammar.
  (let [{:keys [kind value span children]} (nodes id)]
    (case kind
      :vector (mapv #(selector-datum nodes %) children)
      (:symbol :keyword) value
      (diagnostics/fail! "RC-SELECTOR" "Use a literal platform selector."
                         {:source-span span :stage :read-source :form-id id}))))

(defn- branches! [nodes {:keys [kind children span form-id]}]
  (let [args (nodes (first children))
        ids (:children args)]
    (when-not (and (= 1 (count children)) (= :list (:kind args))
                   (seq ids) (even? (count ids)))
      (diagnostics/fail! "RC-PAIRS" "Expected a nonempty list of selector and form pairs."
                         {:source-span span :stage :read-source :form-id form-id}))
    (mapv (fn [[selector body]]
            (when (and (= kind :reader-splice)
                       (not (#{:list :vector} (:kind (nodes body)))))
              (diagnostics/fail! "RC-SPLICE" "Each splice body must be a list or a vector."
                                 {:source-span (:span (nodes body)) :stage :read-source
                                  :form-id body}))
            {:selector (selector-datum nodes selector)
             :span (:span (nodes selector))})
          (partition 2 ids))))

(defn- branch-result! [result branches span descriptor]
  (let [branch (get branches (:index result))]
    (require-accepted! result
                       (or (:span branch) span)
                       (cond-> {:descriptor descriptor :conditional-span span}
                         branch (assoc :selector (:selector branch))))))

(defn- select-occurrences! [products dispatch]
  (let [tree (:form-tree products)
        nodes (into {} (map (juxt :form-id identity)) tree)
        graph (occurrence-graph tree)
        roots (:root-form-ids products)
        pairs (mapv (fn [node] [(:form-id node) (branches! nodes node)]) dispatch)
        authority (project! 'rc-authority [graph roots (or (:target *destination*)
                                                           (:target *request*))])
        _ (require-accepted! authority (or (:span (nodes (:form-id authority)))
                                           (:span (nodes (first roots))))
                             {:descriptor *destination*})
        platforms (registry)
        _ (doseq [target (sort-by str (:targets authority))]
            (when-not (contains? (:backends platforms) target)
              (diagnostics/fail!
               (if (contains? (:platforms platforms) target) "RC-UNSUPPORTED" "RC-UNKNOWN")
               "Declare only registered targets with reader support."
               {:stage :read-source :source-span (:span (nodes (first roots)))
                :facts {:target target :declared-targets (:targets authority)}})))
        descriptor (or *destination* (validate-destination!
                                      (local-destination (:target authority)) :local))
        ;; Validate every selector. Only reached occurrences may demand
        ;; a decision or propagate a missing-version or no-match diagnostic.
        prepared (select! 'rc-prepare-choices [pairs descriptor platforms])
        _ (when-not (= :accepted (:status prepared))
            (let [id (:form-id prepared)]
              (branch-result! prepared (get (into {} pairs) id) (:span (nodes id)) descriptor)))
        result (project! 'rc-project [graph roots (:choices prepared)])
        bad-id (:form-id result)]
    (when-not (= :accepted (:status result))
      (branch-result! result (get (into {} pairs) bad-id)
                      (:span (nodes bad-id)) descriptor))
    (assoc result :descriptor descriptor :declared-targets (:targets authority)
           :portable? (true? (:portable? authority))
           :nodes nodes)))

(defn- selected-tree [{:keys [edges selected-occurrences nodes]}]
  (let [parents (reduce-kv
                 (fn [m parent children]
                   (reduce #(assoc %1 %2 parent) m children))
                 {} (dissoc edges :root))
        ;; Reverse preorder supplies each child's selected value before
        ;; its parent. A child keeps its original source ID after a splice.
        rebuilt
        (reduce (fn [m id]
                  (let [node (nodes id)
                        children (edges id)
                        changed? (or (not= children (:children node))
                                     (some #(not (identical? (nodes %) (m %))) children))
                        selected (if changed?
                                   (reader/project-selected-node node children m)
                                   node)]
                    (assoc m id (if (= (:parent-form-id selected) (parents id))
                                  selected
                                  (assoc selected :parent-form-id (parents id))))))
                {} (rseq selected-occurrences))
        roots (:root edges)
        records (mapv (fn [i id]
                        (let [{:keys [kind value span]} (rebuilt id)]
                          {:form-id id :parent-form-id nil :kind kind :form value
                           :span (assoc span :form-index i)}))
                      (range) roots)]
    {:form-tree (mapv rebuilt selected-occurrences)
     :root-form-ids roots :parsed-records records :parsed-values (mapv :form records)}))

(defn- require-r2-source! [path ^String text]
  ;; Some in-memory and hosted proof callers supply a decoded snapshot
  ;; directly. Bind any refusal to that snapshot without reopening the file.
  (when-not (source-unit/uniform-source? path)
    (reader/reject-source-path!
     #'source-unit/uniform-source-extension #'source-unit/canonical-source-extensions
     #'digest/sha256-bytes-hex #'diagnostics/fail! (str path) (.getBytes text StandardCharsets/UTF_8))))

(defn- project-dispatches! [source-path source-text products dispatch]
  (require-r2-source! source-path source-text)
  (let [owners (identities)
        {:keys [descriptor selected-occurrences decisions nodes declared-targets]
         :as selection} (binding [*destination* (destination-for source-path)
                                  *request* (when (and *request*
                                                       (= (source-key source-path)
                                                          (:path *request*)))
                                              *request*)]
                          (select-occurrences! products dispatch))
        selected (selected-tree selection)
        receipt {:reader-revision :r2 :registry-revision (:registry descriptor)
                 :owner-identities owners :descriptor descriptor
                 :declared-targets declared-targets
                 :portable? (:portable? selection)
                 :source-hash (str "sha256:" (digest/sha256-hex source-text))
                 :selected-occurrences selected-occurrences
                 :decisions (mapv #(assoc % :span (:span (nodes (:form-id %)))
                                          :inserted (into [] (:inserted %)))
                                  decisions)}]
    (when-not (= owners (identities))
      (diagnostics/fail! "RC-DESCRIPTOR" "Reader owners changed during selection."
                         {:source-span (:span (first dispatch))}))
    (remember-selection! source-path receipt (first (:parsed-values selected)))
    (assoc (merge products selected)
           :reader-selection receipt :unselected-products products)))

(defn select-products!
  "Produce the ordinary C2 shape over selected occurrences. Retain the
   lossless product for authentication, tooling and source diagnostics."
  [source-path source-text products]
  (when (and *receipt-index* (seq @*receipt-index*))
    (let [key (source-key source-path)]
      (when (and (contains? @*receipt-index* key)
                 (nil? (receipt-for source-path source-text)))
        (swap! *receipt-index* dissoc key))))
  (let [dispatch (when (.contains ^String source-text "#?")
                   (filterv #(dispatch-kinds (:kind %)) (:form-tree products)))]
    (if (seq dispatch)
      (project-dispatches! source-path source-text products dispatch)
      products)))

(defn read-views!
  "Tooling entrypoint for an immutable, already decoded source snapshot.
   No compiler artifact or authority can be supplied through this entrypoint."
  [source-path source-text]
  (let [read! (requiring-resolve 'uniform.bootstrap/c2-reader-products-clojure-oracle)
        options @(requiring-resolve 'uniform.bootstrap/standard-reader-options)]
    (reader/with-stage0-host-numeric-literals
      #(read! source-path source-text options))))

(defn read-lossless-views!
  "Read every source occurrence for formatting without selecting a destination.

  Unlike read-views!, this returns the complete C2 compatibility-reader product
  and never creates selection authority or substitutes an inferred descriptor."
  [source-path source-text]
  (let [read! (requiring-resolve
               'uniform.bootstrap/c2-reader-products-lossless-clojure-oracle)
        options @(requiring-resolve 'uniform.bootstrap/standard-reader-options)]
    (reader/with-stage0-host-numeric-literals
      #(read! (str source-path) source-text options))))
