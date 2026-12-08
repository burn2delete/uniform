;; One lexical candidate-input seam, not a report cache. The two Macro owner
;; checks in the later construction proof and public verification stay fresh.
(defn- resolution-construction-eligible? []
  (and (some? (sh06-resolution-reader-invocation))
       (nil? (sh07-proof-transaction-context!))))

(declare ^:private resolution-construction-inputs
         ^:private resolution-construction-check!)

(defn- resolution-construction-fail! [source-path reason]
  (sh06-resolution-boundary-fail!
   "C5-UNRESOLVED" source-path reason {} {:reason reason}))

(defn- resolution-construction-binding-view [binding]
  ;; Include the actual plan and input key, not only advertised digest fields.
  (dissoc binding :source-text))

(defn- resolution-construction-envelope-source [source-path]
  ;; Observation only: this obtains no AE authority or private owner token.
  (let [anchor (.normalize (.toAbsolutePath
                           (.toPath (java.io.File. (p15-s23-c11-mir-resolve-source-path)))))
        relative (java.nio.file.Paths/get p15-s23-c11-mir-source-relative-path (make-array String 0))]
    (when-not (.endsWith anchor relative)
      (resolution-construction-fail! source-path :construction-envelope-location))
    (let [root (loop [path anchor n (.getNameCount relative)]
                 (if (zero? n) path (recur (.getParent path) (dec n))))
          location (.normalize (.resolve root p15-s23-sh02-source-relative-path))]
      (select-keys (c2-pass-cache/source-snapshot! (str location))
                   [:canonical-path :byte-count :bytes-hash]))))

(defn- resolution-construction-environment []
  {:thread (.getId (Thread/currentThread))
   :context (sh07-proof-transaction-context!)
   :invocation (sh06-resolution-reader-invocation)
   :operation-binding (resolution-construction-binding-view *sh06-resolution-operation-binding*)})

(defn- resolution-construction-dependencies [source-path invocation]
  (sh03-reader-authenticated-envelope-options source-path invocation)
  (let [macro-source-mode (or (:macro-source-mode *sh06-resolution-operation-binding*)
                              :pinned)
        dependencies
        {:reader-source (dissoc (sh03-reader-read-selected-source-bytes!
                                source-path (:reader-source-path invocation)) :bytes)
         :reader (resolution-construction-binding-view
                  (:binding (sh03-reader-verification-invocation! source-path invocation)))
         :syntax (resolution-construction-binding-view
                  (sh04-syntax-current-binding! source-path invocation))
         :macro (resolution-construction-binding-view
                 (sh05-macro-current-binding! source-path invocation macro-source-mode))
         :resolver (resolution-construction-binding-view (sh06-resolution-current-binding! source-path))
         :resolver-inputs (sh06-resolution-current-source-key)
         :envelope-source (resolution-construction-envelope-source source-path)}]
    (when-not (= :passed (:status (p15-s23-trusted-carrier-validation dependencies :default-only :hosted-initializer)))
      (resolution-construction-fail! source-path :construction-dependency-carrier))
    dependencies))

(defn- resolution-construction-observe [source-path invocation]
  (try
    (resolution-construction-dependencies source-path invocation)
    (catch InterruptedException interrupted
      (.interrupt (Thread/currentThread))
      (throw interrupted))
    ;; Optional observations may be stricter than the owning reader (for
    ;; example secure snapshot link/permission policy). No new admission gate.
    (catch Exception _ ::unavailable)))

(defn- resolution-construction-roots []
  ;; Explicit short-seam drift boundary. No namespace scan or missing roots;
  ;; later actual owner verification remains the acceptance authority.
  (mapv (fn [v] [v (var-get v)])
        [#'uniform.resolution/boundary-fail! #'uniform.resolution/resolve-source-path
         #'uniform.resolution/read-current-source! #'uniform.resolution/read-pinned-source!
         #'uniform.resolution/plan-identities #'uniform.resolution/build-plan-binding!
         #'uniform.resolution/source-key #'uniform.resolution/binding-current!
         #'uniform.resolution/current-plan-binding! #'uniform.resolution/execute!
         #'uniform.resolution/candidate-for
         #'uniform.resolution/core-record
         #'uniform.resolution/core-records
         #'uniform.resolution/definition-kind
         #'uniform.resolution/definition-records
         #'uniform.resolution/envelope-id
         #'uniform.resolution/package-record
         #'uniform.resolution/request-overrides
         #'uniform.resolution/semantic-span
         #'uniform.resolution/source-revision-id
         #'known-source-profiles
         #'sh06-resolution-all-core-symbols
         #'sh06-resolution-core-record
         #'sh06-resolution-definition-kind
         #'sh06-resolution-semantic-span
         #'sh06-resolution-special-symbols
         #'sh06-resolution-type-symbols
         #'uniform.resolution/dependency-record
         #'uniform.resolution/explicit-candidate-records
         #'uniform.resolution/import-binding-records
         #'uniform.resolution/import-records
         #'sh06-resolution-dependency-record
         #'source-span
         #'uniform.resolution/analysis-inputs
         #'uniform.resolution/dependency-edges
         #'uniform.resolution/fixed-vector-pattern?
         #'uniform.resolution/let-loop-binding-paths
         #'uniform.resolution/match-pattern-binding-paths
         #'uniform.resolution/unique-match-binding-paths
         #'sh06-fixed-vector-pattern?
         #'sh06-let-loop-binding-paths
         #'sh06-match-pattern-binding-paths
         #'sh06-unique-match-binding-paths
         #'sh06-resolution-artifact-identity-input
         #'sh06-resolution-artifact-identity-input-with-chunks
         #'sh06-resolution-envelope-summary-with-chunks
         #'sh06-resolution-identity-chunks
         #'sh06-resolution-order-compatibility
         #'sh06-resolution-product-identity-chunks
         #'uniform.resolution/artifact-id
         #'uniform.resolution/artifact-identity-input
         #'uniform.resolution/artifact-identity-input-with-chunks
         #'uniform.resolution/envelope-summary
         #'uniform.resolution/envelope-summary-with-chunks
         #'uniform.resolution/identity-chunks
         #'uniform.resolution/product-identity-chunks
         #'uniform.resolution/product-projections
         #'resolution-stage-system-property
         #'sh06-resolution-boundary-keys
         #'sh06-resolution-envelope-stage
         #'sh06-resolution-sealed-artifact-kind
         #'sh06-resolution-source-relative-path
         #'uniform.resolution/boundary-keys-for
         #'uniform.resolution/envelope-descriptor
         #'c5-resolution-diagnostic-ids
         #'c5-resolution-governing-document
         #'sh06-resolution-adapter-contract
         #'sh06-resolution-product-projections
         #'sh06-resolution-sh02-descriptor
         #'uniform.resolution/assemble-candidate
         #'uniform.resolution/base-request
         #'uniform.resolution/diagnostic-origin
         #'uniform.resolution/module-request
         #'sh06-resolution-artifact-keys
         #'sh06-resolution-artifact-verification*
         #'sh06-resolution-artifact-verification-bounded*
         #'sh06-resolution-boundary-keys-for
         #'sh06-resolution-carrier-validation
         #'sh06-resolution-component-validations
         #'sh06-resolution-contained-verification-failure
         #'sh06-resolution-context-plan-binding!
         #'sh06-resolution-envelope-source-options
         #'sh06-resolution-execution-boundary-contract
         #'sh06-resolution-module-request
         #'sh06-resolution-pass-contract
         #'sh06-resolution-request
         #'sh06-resolution-run-request!
         #'uniform.resolution/verification-failure
         #'uniform.resolution/verify*
         #'uniform.resolution/verify-contained*
         #'uniform.resolution/verify-current*
         #'uniform.resolution/verify
         #'c5-resolution-fail!
         #'p15-s23-sh02-sha256-id?
         #'sh06-resolution-boundary-fail!
         #'sh06-resolution-digest-reference
         #'sh06-resolution-execute!
         #'sh06-resolution-raise-rejection!
         #'sh06-resolution-require-carrier!
         #'sh06-resolution-resolve-analysis!
         #'sh06-resolution-resolve-declared-id!
         #'sh06-resolution-resolve-digest-requests!
         #'sh06-resolution-resolve-record-binding-id!
         #'uniform.resolution/digest-reference
         #'uniform.resolution/order-compatibility
         #'uniform.resolution/raise-rejection!
         #'uniform.resolution/require-carrier!
         #'uniform.resolution/resolve-analysis!
         #'uniform.resolution/resolve-declared-id!
         #'uniform.resolution/resolve-digest-requests!
         #'uniform.resolution/resolve-record-binding-id!
         #'uniform.resolution/run-request!
         #'resolution-stage-operations #'resolution-stage-defaults #'resolution-stage-input
         #'sh06-authenticated-sh05-parent! #'sh06-resolution-verify-sh05
         #'sh05-macro-artifact-verification #'sh05-macro-artifact-verification*
         #'sh07-proof-transaction-report #'sh07-proof-transaction-context!
         #'sh06-resolution-validate-c3! #'c3-syntax-validate! #'c3-artifact-id
         #'c3-syntax-capability-proof #'c3-syntax-stream-reader-products-authentic?
         #'c3-current-reader-revision-authentic? #'sh05-macro-artifact-id
         #'sh03-reader-authenticated-envelope-options #'sh03-reader-verification-invocation!
         #'sh03-reader-invocation-source! #'sh03-reader-current-binding!
         #'sh03-reader-read-selected-source-bytes! #'sh04-syntax-current-binding!
         #'sh04-syntax-selection! #'sh04-syntax-read-current-source!
         #'sh04-development-syntax-contract #'sh04-development-syntax-diagnostics
         #'sh04-development-syntax-data! #'sh04-development-syntax-interface!
         #'sh04-development-syntax-binding! #'sh04-development-syntax-binding?
         #'sh04-syntax-assembly-binding! #'sh04-development-syntax-context!
         #'sh04-development-syntax-verification-context!
         #'sh04-syntax-verification-binding!
         #'sh04-syntax-public-function-shapes #'sh04-syntax-source-relative-path
         #'sh04-syntax-resolve-source-path #'sh04-syntax-plan-identities
         #'p15-s23-c11-mir-digest #'read-forms #'parse-module
         #'c-backend-canonical-value #'sha256-hex
         #'c-backend-stage2-plan-emitter-source-rule!
         #'sh04-syntax-read-pinned-source! #'sh05-macro-current-binding!
         #'sh05-macro-read-pinned-source! #'sh06-resolution-current-binding!
         #'sh06-resolution-binding-current! #'sh06-resolution-current-source-key
         #'sh06-resolution-reader-invocation #'p15-s23-c11-mir-resolve-source-path
         #'c2-pass-cache/source-snapshot! #'p15-s23-stage2-sh02-descriptor-envelope
         #'p15-s23-stage2-sh02-descriptor-envelope-verify!
         #'c-backend-stage2-plan-emitter-source-rule! #'p15-s23-trusted-carrier-validation
         #'reader-canonical-hash #'sh03-reader-canonical-digest #'p15-s23-c6c10-canonical-digest
         #'parse-module #'sh06-resolution-import-records #'sh06-resolution-explicit-candidate-records
         #'sh06-resolution-analysis-inputs #'sh06-resolution-source-revision-id
         #'sh06-resolution-package #'sh06-resolution-definition-records
         #'sh06-resolution-import-binding-records #'sh06-resolution-core-records
         #'sh06-resolution-dependency-edges #'sh06-resolution-envelope-id
         #'sh05-macro-uniform-verifier-report #'sh05-macro-sh02-descriptor
         #'sh05-macro-envelope-summary #'sh05-source-syntax-stream #'sh05-defn-form?
         #'sh05-expanded-syntax-object #'sh05-package-trace #'sh05-macro-trace-id
         #'sh05-expanded-syntax-stream-id #'sh05-expanded-graph-valid? #'sh05-expanded-graph
         #'sh04-syntax-reader-binding #'sh05-macro-version #'sh05-macro-expected-source-byte-count
         #'sh05-macro-artifact-keys #'sh05-macro-envelope-stage #'sh05-macro-sealed-artifact-kind
         #'sh05-macro-source-relative-path #'p15-s23-c11-mir-source-relative-path
         #'p15-s23-sh02-source-relative-path #'sh06-authenticated-source-snapshot!
         #'resolution-base-request-from-authenticated-parent #'resolution-construction-inputs
         #'resolution-construction-eligible? #'resolution-construction-fail!
         #'resolution-construction-binding-view #'resolution-construction-envelope-source
         #'resolution-construction-environment #'resolution-construction-dependencies
         #'resolution-construction-observe #'resolution-construction-roots
         #'resolution-construction-check!]))

(defn- resolution-construction-exact-equal?
  [a b]
  (if (identical? a b)
    true
    (if (or (nil? a) (nil? b))
      false
      (let [ca (class a)]
        (when (identical? ca (class b))
          (when (or (not (instance? clojure.lang.IObj a))
                    (resolution-construction-exact-equal?
                     (.meta ^clojure.lang.IObj a)
                     (.meta ^clojure.lang.IObj b)))
            (cond
              (map? a)
              (and (= (count a) (count b))
                   (every? (fn [[k v]]
                             (when-let [e (find b k)]
                               (and (resolution-construction-exact-equal? k (key e))
                                    (resolution-construction-exact-equal? v (val e)))))
                           a))
              (vector? a)
              (and (= (count a) (count b))
                   (every? true? (map resolution-construction-exact-equal? a b)))
              (set? a)
              (and (= (count a) (count b))
                   (every? (fn [x]
                             (let [hit (get b x ::missing)]
                               (and (not= ::missing hit)
                                    (resolution-construction-exact-equal? x hit))))
                           a))
              (seq? a)
              (loop [sa (seq a) sb (seq b)]
                (cond
                  (and (nil? sa) (nil? sb)) true
                  (or (nil? sa) (nil? sb)) false
                  (resolution-construction-exact-equal? (first sa) (first sb))
                  (recur (next sa) (next sb))
                  :else false))
              :else (= a b))))))))

(defn- resolution-construction-check!
  [source-path parent environment roots before]
  (when-not (and (every? (fn [[v value]] (identical? value (var-get v))) roots)
                 (= environment (resolution-construction-environment)))
    (resolution-construction-fail! source-path :construction-parent-dependency-drift))
  (when-not (= ::unavailable before)
    (let [after (resolution-construction-observe source-path (:invocation environment))
          ;; This rule is trusted only AFTER the unchanged full parent gate.
          rule (get-in parent [:uniform-macro-boundary :authenticated-envelope :source-rule])
          observed (:envelope-source before)]
      (when-not (and (resolution-construction-exact-equal? before after)
                     (= (:byte-count observed) (:source-byte-count rule))
                     (= (:bytes-hash observed) (:source-content-hash rule))
                     (every? (fn [[v value]] (identical? value (var-get v))) roots)
                     (= environment (resolution-construction-environment)))
        (resolution-construction-fail! source-path :construction-parent-dependency-drift)))))

(defn- resolution-construction-inputs [source-path parent legacy?]
  (when-not (= :passed (:status (p15-s23-trusted-carrier-validation parent :default-only :hosted-initializer)))
    ;; Never inspect an untrusted carrier while building this diagnostic.
    (resolution-construction-fail! source-path :authenticated-sh05-macro-parent))
  (let [environment (resolution-construction-environment)
        invocation (:invocation environment)
        _ (when-not (and invocation (nil? (:context environment)))
            (resolution-construction-fail! source-path :construction-parent-invocation))
        roots (resolution-construction-roots)
        before (resolution-construction-observe source-path invocation)
        ;; No inherited context is eligible, so this is a real owner execution.
        _ (sh06-authenticated-sh05-parent! source-path parent)
        source-before (sh06-authenticated-source-snapshot!
                       source-path (get-in parent [:uniform-macro-boundary
                                                   :authenticated-sh04-artifact :c2-reader-artifact])
                       :source-authentication-before-c5 legacy?)
        _ (resolution-construction-check! source-path parent environment roots before)
        base (if (= ::unavailable before)
               (sh06-resolution-base-request-data source-path parent {})
               (resolution-base-request-from-authenticated-parent source-path parent {}))]
    (resolution-construction-check! source-path parent environment roots before)
    {:source-before source-before :base base}))
