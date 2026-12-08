;; A construction-local proof fact. No caller can supply this through a public
;; API; no report survives the invocation or crosses an independent audit.
(defn- sh07-core-construction-binding-view [binding]
  (select-keys binding [:artifact :status :source-path :source-byte-count
                       :source-content-hash :plan-semantic-hash :functions-semantic-hash
                       :function-count :function-names-hash :function-shapes-hash
                       :public-function-hashes :public-function-shapes :input-key :plan
                       :source-mode :revision-status :source-authority]))

(def ^:private sh07-core-macro-source-modes
  #{:pinned :development-current})

(def ^:private sh07-core-macro-provenance-keys
  [:source-mode :revision-status :source-authority])

(declare ^:private sh07-core-build-verified-artifact ^:private sh07-core-artifact-base)

(defn- sh07-core-construction-fail! [source-path reason]
  (throw (ex-info "SH-07 construction dependencies changed"
                  {:id "C6-VERIFY" :stage :core-lowering :source-path source-path
                   :reason reason})))

(defn- sh07-core-construction-reader-invocation
  "Keep the Reader envelope contract exact while retaining Macro mode for SH05/SH06.

  The Macro source mode is authenticated by the upstream artifact and is not a
  Reader option.  SH07 therefore carries it in the full invocation, but strips
  it at every C3/SH03 boundary that accepts only the Reader map.
  "
  [invocation]
  (if (map? invocation)
    (dissoc invocation :macro-source-mode)
    invocation))

(defn- sh07-core-construction-macro-source-mode
  "Resolve Macro mode from the authenticated artifact, then bind the caller to it.

  Missing mode preserves the historical pinned default.  A caller-provided mode
  is only an assertion about the authenticated artifact; it never selects a
  different source by itself.
  "
  [artifact invocation]
  (let [resolution-mode
        (get-in artifact [:uniform-resolution-boundary :plan-binding
                          :macro-source-mode])
        macro-mode
        (get-in artifact [:sh05-macro-artifact :uniform-macro-boundary
                          :plan-binding :source-mode])
        authenticated-mode (or resolution-mode macro-mode :pinned)
        requested-mode (if (map? invocation)
                         (or (:macro-source-mode invocation) :pinned)
                         :pinned)]
    (when-not (contains? sh07-core-macro-source-modes authenticated-mode)
      (sh07-core-construction-fail!
       (or (get-in artifact [:provenance :source-path]) "<sh07-core-input>")
       :authenticated-macro-source-mode))
    (when-not (contains? sh07-core-macro-source-modes requested-mode)
      (sh07-core-construction-fail!
       (or (get-in artifact [:provenance :source-path]) "<sh07-core-input>")
       :requested-macro-source-mode))
    (when (and resolution-mode macro-mode (not= resolution-mode macro-mode))
      (sh07-core-construction-fail!
       (or (get-in artifact [:provenance :source-path]) "<sh07-core-input>")
       :authenticated-macro-source-binding-drift))
    (when-not (= authenticated-mode requested-mode)
      (sh07-core-construction-fail!
       (or (get-in artifact [:provenance :source-path]) "<sh07-core-input>")
       :macro-source-mode-mismatch))
    authenticated-mode))

(defn- sh07-core-construction-macro-binding
  [artifact source-path invocation]
  (let [source-mode (sh07-core-construction-macro-source-mode artifact invocation)
        binding (sh05-macro-current-binding! source-path invocation source-mode)
        expected (get-in artifact [:sh05-macro-artifact :uniform-macro-boundary
                                    :plan-binding])]
    (when (and expected
               (not= (select-keys binding sh07-core-macro-provenance-keys)
                     (select-keys expected sh07-core-macro-provenance-keys)))
      (sh07-core-construction-fail! source-path :macro-source-binding-drift))
    binding))

(defn- sh07-core-construction-carrier! [artifact]
  (let [shared-passed (java.util.IdentityHashMap.)
        aggregate (p15-s23-trusted-carrier-validation artifact :default-only :hosted-initializer shared-passed)]
    (when-not (= :passed (:status aggregate))
      (sh07-core-construction-fail! "<sh07-core-input>" :trusted-artifact-carrier))
    ;; The aggregate trusted-carrier guard dominates every component lookup.
    (let [components (into (sorted-map)
                      (map (fn [[component path]]
                             [component (p15-s23-trusted-carrier-validation
                                         (get-in artifact path) :default-only :hosted-initializer shared-passed)]))
                      sh06-resolution-component-paths)]
      (when-not (every? #(= :passed (:status %)) (vals components))
        (sh07-core-construction-fail! "<sh07-core-input>" :trusted-semantic-components))
      {:aggregate aggregate :components components})))

(defn- sh07-core-construction-envelope-source
  ([source-path] (sh07-core-construction-envelope-source nil source-path nil))
  ([artifact source-path invocation]
  (if invocation
    ;; The public owner operation freshly snapshots and executes the selected
    ;; source. Its source rule is a dependency bookend, never ingress authority.
    (:source-rule
     (p15-s23-stage2-sh02-descriptor-envelope
      sh06-resolution-envelope-stage sh06-resolution-sealed-artifact-kind
      (get-in artifact [:uniform-resolution-boundary :authenticated-envelope-descriptor])
      source-path
      (sh03-reader-authenticated-envelope-options
       source-path (sh07-core-construction-reader-invocation invocation))))
  ;; Reuse the owner's component-safe, bounded, pinned source reader. This
  ;; obtains no envelope authority and never exposes its lexical token.
  (let [anchor (.normalize (.toAbsolutePath (.toPath (java.io.File. (p15-s23-c11-mir-resolve-source-path)))))
        relative (java.nio.file.Paths/get p15-s23-c11-mir-source-relative-path (make-array String 0))
        root (loop [p anchor n (.getNameCount relative)]
               (if (zero? n) p (recur (.getParent p) (dec n))))
        location (.normalize (.resolve root p15-s23-sh02-source-relative-path))]
    (when-not (.endsWith anchor relative)
      (sh07-core-construction-fail! source-path :envelope-source-location))
    (dissoc (p15-s23-sh02-source-snapshot! source-path root location) :source-bytes)))))

(defn- sh07-core-construction-dependencies
  ([source-path] (sh07-core-construction-dependencies nil source-path nil))
  ([artifact source-path invocation]
  (let [macro-source-mode
        (sh07-core-construction-macro-source-mode artifact invocation)]
    {:core (sh07-core-current-source-key)
   :resolver (sh06-resolution-current-source-key)
   :macro (select-keys (sh05-macro-read-pinned-source! source-path macro-source-mode)
                       [:source-path :source-byte-count :source-content-hash])
   :syntax (select-keys
            (if (and (map? invocation)
                     (contains? invocation :syntax-source-selection))
              (sh04-syntax-read-current-source!
               source-path
               (get-in invocation [:syntax-source-selection :source-path]))
              (sh04-syntax-read-pinned-source! source-path))
            [:source-path :source-byte-count :source-content-hash])
   :envelope (sh07-core-construction-envelope-source artifact source-path invocation)})))

(defn- sh07-core-construction-bindings
  ([source-path] (sh07-core-construction-bindings nil source-path nil))
  ([artifact source-path invocation]
  (let [resolution (sh06-resolution-current-binding! source-path)
        macro (sh07-core-construction-macro-binding artifact source-path invocation)]
    (sh06-resolution-binding-current! source-path resolution)
    {:resolver (sh07-core-construction-binding-view resolution)
     :macro (sh07-core-construction-binding-view macro)
     :syntax (sh07-core-construction-binding-view
              (sh04-syntax-current-binding!
               source-path
               (sh07-core-construction-reader-invocation invocation)))
     :core (sh07-core-construction-binding-view @sh07-core-cached-binding)})))

(defn-
 sh07-core-construction-roots
 []
 (let [capture
       (fn [v]
         ;; The execution Var has two independent invariants: its stable raw
         ;; root and the effective value selected by the private builder.
         ;; Other protected Vars retain the existing raw-root observation.
         [v (if (identical? v #'*sh07-core-execution-binding*)
              {:root (.getRawRoot ^clojure.lang.Var v)
               :outer (var-get v)}
              (.getRawRoot ^clojure.lang.Var v))])]
  (into
   (mapv
    ;; Track operation roots, including under the builder's local plan binding.
    capture
   (concat
    [#'uniform.checked-core/build-plan-binding!
 #'uniform.checked-core/current-plan-binding!
 #'uniform.checked-core/execute!
 #'uniform.checked-core/plan-identities
 #'uniform.checked-core/source-key
 #'uniform.checked-core/source-path
 #'uniform.checked-core/exact-digest-ref-present?
 #'uniform.checked-core/structure-kind
 #'uniform.checked-core/strict-map-index
 #'uniform.checked-core/strict-first-mismatch
 #'uniform.checked-core/strict-structure!
 #'uniform.checked-core/canonical-identical?
 #'uniform.checked-core/rehydrate-candidate-template!
 #'uniform.checked-core/zipper-operation
 #'p15-s23-c6c10-exact-digest-ref-present?
 #'p15-s23-c6c10-structure-kind
 #'p15-s23-c6c10-strict-map-index
 #'p15-s23-c6c10-strict-first-mismatch
 #'p15-s23-c6c10-strict-structure!
 #'p15-s23-c6c10-canonical-identical?
 #'p15-s23-c6c10-rehydrate-candidate-template!
 #'p15-s23-c6c10-digest-ref-shape?
 #'p15-s23-c6c10-canonical-identity
 #'p15-s23-c6c10-canonical-sort-key
 #'p15-s23-c6c10-canonical-digest
 #'p15-s23-c6c10-canonical-record
 #'p15-s23-c6c10-host-fail!
 #'p15-s23-c6c10-resolve-digest-references!
 #'p15-s23-c6c10-unique-resolved-values!
 #'sh07-core-build-binding!
 #'sh07-core-current-binding!
 #'sh07-core-current-source-key
 #'sh07-core-execute!
 #'sh07-core-plan-identities
 #'sh07-core-source-path
 #'checked-core-stage-operations
 #'checked-core-stage-defaults
 #'checked-core-stage-input
 #'sh07-core-cached-binding
 #'sh07-core-development-binding
 #'sh07-core-public-function-shapes
 #'sh07-core-source-relative-path
    #'sh07-core-macro-source-modes
    #'sh07-core-macro-provenance-keys
 #'*sh07-core-execution-binding*
 #'uniform.checked-core/build-form-tree
 #'uniform.checked-core/children
 #'uniform.checked-core/decimal-descriptor
 #'uniform.checked-core/decimal-evidence
 #'uniform.checked-core/decimal-evidence-complete!
 #'uniform.checked-core/macro-trace
 #'uniform.checked-core/neutral-value
 #'uniform.checked-core/parameter-binding-paths
 #'uniform.checked-core/projected-form-id
 #'uniform.checked-core/projected-source-mismatch
 #'uniform.checked-core/projected-syntax-id
 #'uniform.checked-core/root-syntax-id
 #'uniform.checked-core/semantic-macro-trace
 #'uniform.checked-core/semantic-span
 #'uniform.checked-core/source-map-order
 #'uniform.checked-core/source-occurrence-context
 #'uniform.checked-core/source-path-from-resolution
 #'uniform.checked-core/value-kind
 #'sh07-core-build-form-tree
 #'sh07-core-children
 #'sh07-core-decimal-descriptor
 #'sh07-core-decimal-evidence
 #'sh07-core-decimal-evidence-complete!
 #'sh07-core-macro-trace
 #'sh07-core-neutral-value
 #'sh07-core-parameter-binding-paths
 #'sh07-core-projected-form-id
 #'sh07-core-projected-source-mismatch
 #'sh07-core-projected-syntax-id
 #'sh07-core-root-syntax-id
 #'sh07-core-semantic-macro-trace
 #'sh07-core-semantic-span
 #'sh07-core-source-map-order
 #'sh07-core-source-occurrence-context
 #'sh07-core-source-path-from-resolution
 #'sh07-core-value-kind
 #'uniform.checked-core/alias-name
 #'uniform.checked-core/binding-order
 #'uniform.checked-core/fragment-coverage
 #'uniform.checked-core/fragment-manifest
 #'uniform.checked-core/fragment-record
 #'uniform.checked-core/module-assembly-manifest
 #'uniform.checked-core/lineage
 #'uniform.checked-core/lineage-with-semantic-trace
 #'uniform.checked-core/projection-binding-input
 #'sh07-b13-alias-name
 #'sh07-b13-binding-order
 #'sh07-b13-fragment-coverage
 #'sh07-b13-fragment-manifest
 #'sh07-b13-fragment-record
 #'sh07-b13-module-assembly-manifest
 #'sh07-core-lineage
 #'sh07-core-lineage-with-semantic-trace
 #'sh07-core-projection-binding-input
 #'uniform.checked-core/authenticated-request
 #'uniform.checked-core/digest-reference-ordinal
 #'uniform.checked-core/request-from-verified-upstream
 #'uniform.checked-core/resolve-reference!
 #'uniform.checked-core/resolve-reference-vector!
 #'uniform.checked-core/semantic-binding
 #'uniform.checked-core/semantic-projection-id
 #'uniform.checked-core/semantic-resolution
 #'uniform.checked-core/semantic-var-reference
 #'sh07-core-authenticated-request
 #'sh07-core-digest-reference-ordinal
 #'sh07-core-request-from-verified-upstream
 #'sh07-core-resolve-reference!
 #'sh07-core-resolve-reference-vector!
 #'sh07-core-semantic-binding
 #'sh07-core-semantic-projection-id
 #'sh07-core-semantic-resolution
 #'sh07-core-semantic-var-reference
 #'uniform.checked-core/digest-requests
 #'uniform.checked-core/resolve-digest-preimage!
 #'uniform.checked-core/resolve-result
 #'uniform.checked-core/semantic-error-handler
 #'uniform.checked-core/semantic-error-transfer
 #'uniform.checked-core/semantic-identity-preimage
 #'uniform.checked-core/semantic-mutation
 #'uniform.checked-core/semantic-node
 #'sh07-core-digest-requests
 #'sh07-core-resolve-digest-preimage!
 #'sh07-core-resolve-result
 #'sh07-core-semantic-error-handler
 #'sh07-core-semantic-error-transfer
 #'sh07-core-semantic-identity-preimage
 #'sh07-core-semantic-mutation
 #'sh07-core-semantic-node
 #'uniform.checked-core/canonical-artifact
 #'uniform.checked-core/public-decimal-presentation
 #'uniform.checked-core/raise-diagnostic!
 #'uniform.checked-core/request-diagnostic!
 #'sh07-core-canonical-artifact
 #'sh07-core-public-decimal-presentation
 #'sh07-core-raise-diagnostic!
 #'sh07-core-request-diagnostic!
 #'uniform.checked-core/request-preflight!
 #'uniform.checked-core/run-structural-request-for-test
 #'uniform.checked-core/run-request-for-test
 #'sh07-core-request-preflight!
 #'sh07-core-run-structural-request-for-test
 #'sh07-core-run-request-for-test
 #'checked-core-with-execution-binding
 #'uniform.checked-core/error-transfers-coherent?
 #'uniform.checked-core/projection-diagnostic!
 #'sh07-core-error-transfers-coherent?
 #'sh07-core-projection-diagnostic!
 #'uniform.checked-core/descendant-node-ids
 #'uniform.checked-core/handler-group-coherent?
 #'uniform.checked-core/error-handlers-coherent?
 #'sh07-core-descendant-node-ids
 #'sh07-b9-handler-group-coherent?
 #'sh07-core-error-handlers-coherent?
 #'sh07-b9-handler-descriptor-keys
 #'uniform.checked-core/match-branch-tree
 #'uniform.checked-core/match-products-coherent?
 #'uniform.checked-core/match-guard-source
 #'uniform.checked-core/match-guard-valid?
 #'uniform.checked-core/match-pattern-graph-complete?
 #'uniform.checked-core/match-pattern-record-coherent?
 #'uniform.checked-core/match-clause
 #'uniform.checked-core/match-guard-source-valid?
 #'uniform.checked-core/match-group-coherent?
 #'sh07-b11-branch-tree
 #'sh07-core-match-products-coherent?
 #'sh07-b11-guard-source
 #'sh07-b11-guard-valid?
 #'sh07-b11-match-pattern-graph-complete?
 #'sh07-b11-match-pattern-record-coherent?
 #'sh07-b11-clause
 #'sh07-b11-guard-source-valid?
 #'sh07-b11-match-group-coherent?
 #'sh07-b11-match-clause-keys
 #'sh07-b11-match-pattern-record-keys
 #'uniform.checked-core/verification-checks
 #'uniform.checked-core/proof-from-checks
 #'uniform.checked-core/exact-comparison-value
 #'uniform.checked-core/artifact-identity-input
 #'uniform.checked-core/verification-report
 #'sh07-core-verification-checks
 #'sh07-core-proof-from-checks
 #'sh07-core-exact-comparison-value
 #'sh07-core-artifact-identity-input
 #'sh07-core-verification-report
 #'uniform.checked-core/artifact-base
 #'sh07-core-artifact-base
 #'sh07-core-adapter-contract
 #'sh07-core-governing-document]
    (filter var? (vals checked-core-stage-defaults))))
   (mapv
    (fn
     [name]
     (let [v (ns-resolve 'uniform.bootstrap name)] (capture v)))
    '[sh06-resolution-artifact-verification
     sh06-resolution-artifact-verification-contained
     sh06-resolution-artifact-verification*
     sh06-resolution-artifact-verification-bounded*
     sh05-macro-artifact-verification
     sh05-macro-artifact-verification*
     sh07-proof-transaction-report
     c3-syntax-capability-proof
     c3-syntax-stream-reader-products-authentic?
     c3-current-reader-revision-authentic?
     sh04-syntax-reader-binding
     p15-s23-stage2-sh02-descriptor-envelope-verify!
     p15-s23-stage2-sh02-descriptor-envelope
     sh03-reader-authenticated-envelope-options
     p15-s23-sh02-source-snapshot!
     sh07-core-current-source-key
     sh06-resolution-current-source-key
     sh05-macro-read-pinned-source!
     sh04-syntax-read-pinned-source!
     sh04-syntax-read-current-source!
     sh07-core-current-binding!
     sh06-resolution-current-binding!
     sh06-resolution-binding-current!
     sh05-macro-current-binding!
     sh04-syntax-current-binding!
     sh07-core-construction-dependencies
     sh07-core-construction-bindings
     sh07-core-construction-reader-invocation
     sh07-core-construction-macro-source-mode
     sh07-core-construction-macro-binding
     sh07-core-construction-envelope-source
     sh07-core-construction-carrier!
     sh07-core-construction-reader
     sh07-core-construction-catalog
     sh07-core-construction-envelope!
     sh07-core-construction-check!
     sh07-core-run-with-construction
     sh07-core-build-verified-artifact
     sh07-core-request-from-verified-upstream
     sh07-core-run-structural-request-for-test
     sh07-core-execute!
     sh07-core-verification-checks
     sh07-core-proof-from-checks]))))

(defn- sh07-core-construction-phase []
  (when-let [context (sh07-proof-transaction-context!)]
    {:context context
     :phase (select-keys @context [:owner-thread-id :open? :phase :epoch])}))

(defn- sh07-core-construction-catalog [report]
  (let [checks (set (keys (:checks report)))]
    {:check-catalog checks
     :check-catalog-hash
     (reader-canonical-hash {:schema-version 1 :domain :uniform/sh06-final-verification-checks
                            :checks (vec (sort checks))})}))

(defn- sh07-core-construction-reader
  ([artifact] (sh07-core-construction-reader artifact nil))
  ([artifact invocation]
  ;; The existing C3 predicate authenticates this retained selected revision
  ;; and binding, not a newly loaded default reader or the target source.
  (let [c3 (get-in artifact [:sh05-macro-artifact :uniform-macro-boundary :authenticated-sh04-artifact])]
    (when-not (apply c3-current-reader-revision-authentic?
                    (cond-> [(:c2-reader-artifact c3) (:uniform-syntax-boundary c3)]
                      invocation (conj (sh07-core-construction-reader-invocation invocation))))
      (sh07-core-construction-fail! (sh07-core-source-path-from-resolution artifact)
                                   :construction-selected-reader-drift))
    {:revision (get-in c3 [:c2-reader-artifact :sh03-reader-authentication :reader-source-revision])
     :boundary (select-keys (:uniform-syntax-boundary c3)
                            [:reader-source-revision :reader-semantic-binding])})))

(defn- sh07-core-construction-envelope!
  ([artifact source-path] (sh07-core-construction-envelope! artifact source-path nil))
  ([artifact source-path invocation]
  ;; Preserve the authority owner's operation as well as its source bookend.
  ;; The descriptor was authenticated by this invocation's full SH-06 report.
  (let [boundary (:uniform-resolution-boundary artifact)
        options (when invocation
                  (sh03-reader-authenticated-envelope-options
                   source-path (sh07-core-construction-reader-invocation invocation)))]
    (apply p15-s23-stage2-sh02-descriptor-envelope-verify!
     (cond-> [(:authenticated-envelope boundary) sh06-resolution-envelope-stage sh06-resolution-sealed-artifact-kind
              (:authenticated-envelope-descriptor boundary) source-path]
       options (conj options))))))

(defn- sh07-core-construction-check! [facts]
  (let [{:keys [artifact report source-path dependencies bindings roots phase carrier reader catalog thread invocation]} facts]
    (when-not (and (= thread (.getId (Thread/currentThread)))
                   (= phase (sh07-core-construction-phase))
                   (every? (fn [[v root]]
                             (if (identical? v #'*sh07-core-execution-binding*)
                               (and (identical? (:root root)
                                                 (.getRawRoot ^clojure.lang.Var v))
                                    (identical?
                                     (if (contains? facts :execution-binding)
                                       (:execution-binding facts)
                                       (:outer root))
                                     (var-get v)))
                               (identical? root (.getRawRoot ^clojure.lang.Var v))))
                            roots)
                   (= catalog (sh07-core-construction-catalog report))
                   (= carrier (sh07-core-construction-carrier! artifact))
                   (= reader (sh07-core-construction-reader artifact invocation))
                   (= dependencies (sh07-core-construction-dependencies artifact source-path invocation))
                   (= bindings (sh07-core-construction-bindings artifact source-path invocation)))
      (sh07-core-construction-fail! source-path :construction-dependency-drift))
    (when-let [context (:context phase)]
      (when-not (= catalog
                   (get-in @context [:check-catalogs [:sh06 :final]]))
        (sh07-core-construction-fail! source-path :construction-check-catalog-drift)))
    (sh07-core-construction-envelope! artifact source-path invocation)))

(defn- sh07-core-with-fresh-construction
  ([artifact build] (sh07-core-with-fresh-construction artifact build nil nil))
  ([artifact build invocation]
   (sh07-core-with-fresh-construction artifact build invocation nil))
  ([artifact build invocation preverified-report]
  (try
   (let [carrier (sh07-core-construction-carrier! artifact)
        source-path (sh07-core-source-path-from-resolution artifact)
        _ (when invocation
            (sh03-reader-authenticated-envelope-options
             source-path (sh07-core-construction-reader-invocation invocation)))
        report (or preverified-report
                   (if invocation
                     (sh06-resolution-artifact-verification artifact ::legacy invocation)
                     (sh06-resolution-artifact-verification artifact)))]
    (if-not (= :passed (:status report))
      ;; The caller keeps its existing failed-upstream diagnostic boundary.
      (build {:artifact artifact :report report :invocation invocation})
      (let [dependencies (sh07-core-construction-dependencies artifact source-path invocation)
            bindings (sh07-core-construction-bindings artifact source-path invocation)
            roots (sh07-core-construction-roots)
            phase (sh07-core-construction-phase)
            facts {:artifact artifact :report report :source-path source-path
                   :dependencies dependencies :roots roots :phase phase :carrier carrier
                   :reader (sh07-core-construction-reader artifact invocation)
                   :invocation invocation
                   :bindings bindings
                   :catalog (sh07-core-construction-catalog report)
                   :thread (.getId (Thread/currentThread))}
            _ (sh07-core-construction-check! facts)
            request (sh07-core-request-from-verified-upstream artifact report)
            facts (assoc facts :request request)
            result (build facts)]
        (sh07-core-construction-check! facts)
        result)))
   (catch InterruptedException interrupted
     (.interrupt (Thread/currentThread))
     (throw interrupted)))))

(defn- sh07-core-run-with-construction [artifact request facts]
  (when-not (= :passed (get-in facts [:report :status]))
    (sh07-core-request-diagnostic! request
      {:reason :authenticated-sh06-artifact-required
       :failed-checks (get-in facts [:report :failed-checks])}))
  (when-not (and (identical? artifact (:artifact facts)) (= request (:request facts)))
    (sh07-core-request-diagnostic! request {:reason :authenticated-sh06-request-membership-mismatch}))
  (sh07-core-construction-check! facts)
  (sh07-core-run-structural-request-for-test request))
