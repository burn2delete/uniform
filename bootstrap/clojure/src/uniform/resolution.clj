^{:line 87, :column 18}
(ns
 uniform.resolution
 "Uniform resolution source and plan runtime with explicit temporary seed operations."
 (:require [uniform.reader]
           [uniform.syntax]))

(def ^:private ^:dynamic *verified-sh05-parent* nil)

(def
 ^{:private true} namespace-contract
 '{:public-api
   {order-compatibility
    {:arglists ([order]), :operation-inputs [], :admission :none},
    run-request!
    {:arglists ([source-path binding request operations]),
     :operation-inputs
     [:sh06-resolution-boundary-fail!
      :sh06-resolution-execute!
      :sh06-resolution-raise-rejection!
      :sh06-resolution-require-carrier!
      :sh06-resolution-resolve-analysis!
      :sh06-resolution-resolve-digest-requests!],
     :admission :none},
    diagnostic-origin
    {:arglists
     ([source-path sh05-artifact request diagnostic operations]),
     :operation-inputs
     [:reader-canonical-hash :sh06-resolution-analysis-inputs :sh06-resolution-source-revision-id]},
    resolve-digest-requests!
    {:arglists ([source-path raw-analysis digest-requests operations]),
     :operation-inputs
     [:reader-canonical-hash
      :sh06-resolution-boundary-fail!
      :sh06-resolution-resolve-analysis!],
     :admission :none},
    match-pattern-binding-paths
    {:arglists ([pattern path operations]),
     :operation-inputs [:sh06-match-pattern-binding-paths]},
    resolve-record-binding-id!
    {:arglists ([source-path record resolved-digests slot operations]),
     :operation-inputs [:sh06-resolution-resolve-declared-id!],
     :admission :none},
    definition-records
    {:arglists ([module sh05-artifact operations]),
     :operation-inputs
     [:sh06-resolution-definition-kind
      :sh06-resolution-package
      :sh06-resolution-semantic-span]},
    candidate-for
    {:arglists ([overrides namespace name]), :operation-inputs []},
    current-plan-binding!
    {:arglists ([request-source operations]),
     :operation-inputs
     [:input
      :sh06-resolution-binding-current!
      :sh06-resolution-boundary-fail!
      :sh06-resolution-build-binding!
      :sh06-resolution-current-source-key]},
    analysis-inputs
    {:arglists ([_module sh05-artifact overrides operations]),
     :operation-inputs
     [:reader-canonical-hash
      :sh06-fixed-vector-pattern?
      :sh06-let-loop-binding-paths
      :sh06-resolution-semantic-span
      :sh06-unique-match-binding-paths]},
    resolve-analysis!
    {:arglists
     ([source-path raw-analysis resolved-digests operations]
      [source-path
       raw-analysis
       resolved-digests
       allow-pending-artifact-id?
       operations]),
     :operation-inputs
     [:sh06-resolution-digest-reference
      :sh06-resolution-resolve-analysis!
      :sh06-resolution-resolve-declared-id!
      :sh06-resolution-resolve-record-binding-id!],
     :admission :none},
    dependency-record
    {:arglists
     ([source-path module dependency overrides ordinal operations]),
     :operation-inputs [:reader-canonical-hash :source-span]},
    identity-chunks
    {:arglists ([values operations]),
     :operation-inputs [:reader-canonical-hash]},
    execute!
    {:arglists ([source-path binding function arguments operations]),
     :operation-inputs
     [:p15-s23-stage2-runtime-execute-function
      :sh04-syntax-strip-host-metadata
      :sh06-resolution-boundary-fail!]},
    binding-current!
    {:arglists ([source-path binding operations]),
     :operation-inputs
     [:sh06-resolution-boundary-fail!
      :sh06-resolution-current-source-key]},
    boundary-fail!
    {:arglists
     ([rule source-path missing-field observed facts operations]),
     :operation-inputs [:c5-resolution-fail! :source-span]},
    request-overrides {:arglists ([module]), :operation-inputs []},
    assemble-candidate
    {:arglists
     ([source-path
       sh05-artifact
       contextual?
       module-inputs
       request
       binding
       run
       operations]),
     :operation-inputs
     [:input
      :reader-canonical-hash
      :sh06-resolution-artifact-identity-input-with-chunks
      :sh06-resolution-envelope-summary-with-chunks
      :sh06-resolution-product-identity-chunks
      :sh06-resolution-product-projections
      :sh06-resolution-sh02-descriptor],
     :admission :none},
    let-loop-binding-paths
    {:arglists ([pattern path]), :operation-inputs []},
    product-projections
    {:arglists ([analysis operations]),
     :operation-inputs
     [:reader-canonical-hash :sh06-resolution-order-compatibility]},
    raise-rejection!
    {:arglists ([source-path template operations]),
     :operation-inputs
     [:input
      :c5-resolution-fail!
      :p15-s23-sh02-sha256-id?
      :reader-canonical-hash
      :sh06-resolution-boundary-fail!
      :source-span],
     :admission :none},
    plan-identities
    {:arglists ([plan operations]),
     :operation-inputs
     [:input
      :p15-s23-c11-mir-digest
      :p15-s23-stage2-compiler-artifact-semantic-input]},
    envelope-summary-with-chunks
    {:arglists ([artifact chunks]), :operation-inputs []},
    envelope-summary
    {:arglists ([artifact operations]),
     :operation-inputs
     [:sh06-resolution-envelope-summary-with-chunks
      :sh06-resolution-product-identity-chunks]},
    artifact-id
    {:arglists ([artifact operations]),
     :operation-inputs
     [:reader-canonical-hash
      :sh06-resolution-artifact-identity-input]},
    read-pinned-source!
    {:arglists ([request-source operations]),
     :operation-inputs
     [:input
      :sh06-resolution-boundary-fail!
      :sh06-resolution-read-current-source!]},
    import-binding-records
    {:arglists ([_module imports overrides operations]),
     :operation-inputs
     [:reader-canonical-hash :sh06-resolution-package]},
    verification-failure
    {:arglists ([error]), :operation-inputs [], :admission :none},
    package-record {:arglists ([namespace]), :operation-inputs []},
    source-key
    {:arglists ([operations]),
     :operation-inputs
     [:c-backend-resolve-p15-s23-compiler-source-path
      :p15-s23-stage2-compiler-artifact-source-path
      :sh06-resolution-resolve-source-path
      :sha256-bytes-hex]},
    digest-reference
    {:arglists ([value]), :operation-inputs [], :admission :none},
    core-records
    {:arglists ([operations]),
     :operation-inputs [:input :sh06-resolution-core-record]},
    artifact-identity-input-with-chunks
    {:arglists ([artifact chunks operations]),
     :operation-inputs [:reader-canonical-hash]},
    require-carrier!
    {:arglists ([source-path carrier value operations]),
     :operation-inputs
     [:p15-s23-trusted-carrier-validation
      :sh06-resolution-boundary-fail!],
     :admission :none},
    unique-match-binding-paths
    {:arglists ([pattern path operations]),
     :operation-inputs [:sh06-match-pattern-binding-paths]},
    definition-kind {:arglists ([form]), :operation-inputs []},
    boundary-keys-for
    {:arglists ([boundary operations]), :operation-inputs [:input]},
    base-request
    {:arglists ([source-path sh05-artifact overrides operations]),
     :operation-inputs
     [:parse-module
      :sh06-resolution-analysis-inputs
      :sh06-resolution-core-records
      :sh06-resolution-definition-records
      :sh06-resolution-dependency-edges
      :sh06-resolution-envelope-id
      :sh06-resolution-explicit-candidate-records
      :sh06-resolution-import-binding-records
      :sh06-resolution-import-records
      :sh06-resolution-package
      :sh06-resolution-source-revision-id]},
    artifact-identity-input
    {:arglists ([artifact operations]),
     :operation-inputs
     [:sh06-resolution-artifact-identity-input-with-chunks
      :sh06-resolution-product-identity-chunks]},
    resolve-declared-id!
    {:arglists ([source-path value resolved-digests slot operations]),
     :operation-inputs
     [:p15-s23-sh02-sha256-id?
      :sh06-resolution-boundary-fail!
      :sh06-resolution-digest-reference],
     :admission :none},
    product-identity-chunks
    {:arglists ([artifact operations]),
     :operation-inputs [:sh06-resolution-identity-chunks]},
    envelope-descriptor
    {:arglists ([source-path binding summary operations]),
     :operation-inputs
     [:input :p15-s23-c6c10-canonical-digest :system-property]},
    source-revision-id
    {:arglists ([sh05-artifact operations]),
     :operation-inputs [:reader-canonical-hash]},
    explicit-candidate-records
    {:arglists ([module sh05-artifact overrides operations]),
     :operation-inputs
     [:reader-canonical-hash :sh06-resolution-package :source-span]},
    resolve-source-path
    {:arglists ([operations]),
     :operation-inputs
     [:input :p15-s23-stage2-compiler-artifact-source-path]},
    semantic-span {:arglists ([span ordinal]), :operation-inputs []},
    read-current-source!
    {:arglists ([request-source operations]),
     :operation-inputs
     [:sh06-resolution-boundary-fail!
      :sh06-resolution-resolve-source-path
      :sha256-bytes-hex]},
    module-request
    {:arglists ([sh05-artifact base views]), :operation-inputs []},
    dependency-edges
    {:arglists ([source-path module imports overrides operations]),
     :operation-inputs [:source-span]},
    envelope-id
    {:arglists ([sh05-artifact operations]),
     :operation-inputs [:reader-canonical-hash]},
    build-plan-binding!
    {:arglists ([request-source operations]),
     :operation-inputs
     [:input
      :c-backend-canonical-value
      :c-backend-stage2-plan-emitter-source-rule!
      :p15-s23-stage2-compiler-artifact-plan
      :sh06-resolution-boundary-fail!
      :sh06-resolution-plan-identities
      :sh06-resolution-read-current-source!
      :sha256-hex]},
    verify
    {:arglists ([artifact context operations]),
     :operation-inputs
     [:sh06-resolution-artifact-verification*
      :sh06-resolution-contained-verification-failure],
     :admission :none},
    import-records
    {:arglists ([source-path module overrides operations]),
     :operation-inputs [:sh06-resolution-dependency-record]},
    core-record
    {:arglists ([symbol kind ordinal operations]),
     :operation-inputs [:input :reader-canonical-hash]},
    fixed-vector-pattern?
    {:arglists ([pattern operations]),
     :operation-inputs [:sh06-fixed-vector-pattern?]}},
   :operation-inputs
   [:c-backend-canonical-value
    :c-backend-resolve-p15-s23-compiler-source-path
    :c-backend-stage2-plan-emitter-source-rule!
    :c5-resolution-fail!
    :input
    :p15-s23-c11-mir-digest
    :p15-s23-c6c10-canonical-digest
    :p15-s23-sh02-sha256-id?
    :p15-s23-stage2-compiler-artifact-plan
    :p15-s23-stage2-compiler-artifact-semantic-input
    :p15-s23-stage2-compiler-artifact-source-path
    :p15-s23-stage2-runtime-execute-function
    :p15-s23-stage2-sh02-descriptor-envelope-verify!
    :p15-s23-trusted-carrier-validation
    :parse-module
    :reader-canonical-hash
    :sh04-syntax-strip-host-metadata
    :sh06-fixed-vector-pattern?
    :sh06-let-loop-binding-paths
    :sh06-match-pattern-binding-paths
    :sh06-resolution-analysis-inputs
    :sh06-resolution-artifact-identity-input
    :sh06-resolution-artifact-identity-input-with-chunks
    :sh06-resolution-artifact-verification*
    :sh06-resolution-artifact-verification-bounded*
    :sh06-resolution-binding-current!
    :sh06-resolution-boundary-fail!
    :sh06-resolution-boundary-keys-for
    :sh06-resolution-build-binding!
    :sh06-resolution-carrier-validation
    :sh06-resolution-component-validations
    :sh06-resolution-contained-verification-failure
    :sh06-resolution-context-plan-binding!
    :sh06-resolution-core-record
    :sh06-resolution-core-records
    :sh06-resolution-current-binding!
    :sh06-resolution-current-source-key
    :sh06-resolution-definition-kind
    :sh06-resolution-definition-records
    :sh06-resolution-dependency-edges
    :sh06-resolution-dependency-record
    :sh06-resolution-digest-reference
    :sh06-resolution-envelope-id
    :sh06-resolution-envelope-source-options
    :sh06-resolution-envelope-summary-with-chunks
    :sh06-resolution-execute!
    :sh06-resolution-explicit-candidate-records
    :sh06-resolution-identity-chunks
    :sh06-resolution-import-binding-records
    :sh06-resolution-import-records
    :sh06-resolution-module-request
    :sh06-resolution-order-compatibility
    :sh06-resolution-package
    :sh06-resolution-plan-identities
    :sh06-resolution-product-identity-chunks
    :sh06-resolution-product-projections
    :sh06-resolution-raise-rejection!
    :sh06-resolution-read-current-source!
    :sh06-resolution-request
    :sh06-resolution-require-carrier!
    :sh06-resolution-resolve-analysis!
    :sh06-resolution-resolve-declared-id!
    :sh06-resolution-resolve-digest-requests!
    :sh06-resolution-resolve-record-binding-id!
    :sh06-resolution-resolve-source-path
    :sh06-resolution-run-request!
    :sh06-resolution-semantic-span
    :sh06-resolution-sh02-descriptor
    :sh06-resolution-source-revision-id
    :sh06-resolution-verify-sh05
    :sh06-unique-match-binding-paths
    :sha256-bytes-hex
    :sha256-hex
    :source-span
    :system-property],
   :dependency-direction
   {:requires [clojure.core uniform.reader], :forbids [uniform.bootstrap]},
   :seed-lifetime
   [:cache-atom
    :scoped-operation-binding
    :configuration
    :host-operations],
   :self-hosted? false,
   :private-implementation [verify* verify-contained* verify-current*],
   :governing-contracts
   [D1 D2 D3 D9 L3 C1 C3 C4 C5 C15 TEST2 L2 L7 BOOT8],
   :seed-inputs
   [:*sh06-resolution-operation-binding*
    :c5-resolution-diagnostic-ids
    :c5-resolution-governing-document
    :known-source-profiles
    :sh06-resolution-adapter-contract
    :sh06-resolution-all-core-symbols
    :sh06-resolution-artifact-keys
    :sh06-resolution-boundary-keys
    :sh06-resolution-cached-binding
    :sh06-resolution-envelope-stage
    :sh06-resolution-execution-boundary-contract
    :sh06-resolution-expected-source-byte-count
    :sh06-resolution-expected-source-content-hash
    :sh06-resolution-pass-contract
    :sh06-resolution-public-function-shapes
    :sh06-resolution-sealed-artifact-kind
    :sh06-resolution-source-relative-path
    :sh06-resolution-special-symbols
    :sh06-resolution-type-symbols],
   :unsupported
   [:canonical-c5-admission
    :authenticated-request-construction
    :authenticated-artifact-assembly
    :descriptor-authentication
    :owner-admission-and-verifier-transactions
    :legacy-c5-engine
    :self-hosting
    :seed-retirement
    :migration
    :release
    :performance
    :pattern-typing
    :guard-legality
    :exhaustiveness
    :ownership-moves
    :match-lowering],
   :artifact-inputs
   [:current-source
    :compiler-and-emitter-snapshots
    :plan-records
    :resolution-requests
    :expanded-syntax
    :module-declarations
    :core-catalog
    :module-dependencies
    :candidate-bindings
    :patterns
    :shadow-policy
    :resolved-analysis
    :identity-chunks
    :resolution-product-summary
    :resolution-boundary
    :verified-module-views
    :resolver-run
    :candidate-or-published-artifact
    :raw-resolution-analysis
    :ordered-declared-digests
    :resolution-template],
   :namespace uniform.resolution,
   :diagnostic-ownership
   {:stage
    [:source-plan-boundary
     :host-containment
     :generated-origin-recovery
     :artifact-verification-failure
     :exact-uniform-rejection],
    :catalog :existing-c5-catalog,
    :envelope-admission :existing-authenticated-envelope-owner,
    :resolution-semantics :uniform-source},
   :artifact-outputs
   [:source-identities
    :development-plan-binding
    :function-identities
    :resolution-results
    :declaration-records
    :core-binding-records
    :package-records
    :upstream-references
    :dependency-records
    :import-binding-records
    :explicit-declaration-records
    :lexical-scopes
    :references
    :pattern-binding-paths
    :dependency-edges
    :resolution-products
    :identity-preimages
    :envelope-summaries
    :private-envelope-descriptor
    :boundary-key-set
    :base-resolution-request
    :ordinary-module-request
    :private-candidate-products
    :generated-diagnostic-origin
    :resolution-verification-report
    :verified-resolution-run
    :resolved-declared-identities
    :materialized-analysis],
   :clojure-seed-boundary? true,
   :contract-boundary
   :uniform-resolution-normalization-and-plan-runtime})

(defn
 boundary-fail!
 [rule source-path missing-field observed facts operations]
 (let
  [c5-resolution-fail!
   (.valAt ^clojure.lang.ILookup operations :c5-resolution-fail!)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)]
  (c5-resolution-fail!
   rule
   source-path
   {:source-span (source-span source-path 0),
    :symbol (:symbol facts),
    :syntax-id (:syntax-id facts),
    :namespace (:namespace facts),
    :profile (:profile facts),
    :target (:target facts),
    :candidate-bindings (:candidate-bindings facts),
    :dependency-edge (:dependency-edge facts)}
   {:severity :error,
    :profile (:profile facts),
    :missing-fields [missing-field],
    :facts (merge {:sh06-boundary :uniform-resolution-plan} facts),
    :observed observed})))

(defn
 resolve-source-path
 [operations]
 (let
  [input
   ^{:line 59, :column 41}
   (.valAt ^clojure.lang.ILookup operations :input)
   p15-s23-stage2-compiler-artifact-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-compiler-artifact-source-path)
   anchor
   (java.io.File. (p15-s23-stage2-compiler-artifact-source-path))
   start
   (if (.isDirectory anchor) anchor (.getParentFile anchor))]
  (or
   (loop
    [directory start]
    (when
     directory
     (let
      [candidate
       (java.io.File.
        directory
        (input :sh06-resolution-source-relative-path))]
      (if
       (.isFile candidate)
       (.getPath candidate)
       (recur (.getParentFile directory))))))
   (input :sh06-resolution-source-relative-path))))

(defn
 read-current-source!
 [request-source operations]
 (let
  [sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-resolve-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-source-path)
   sha256-bytes-hex
   (.valAt ^clojure.lang.ILookup operations :sha256-bytes-hex)
   source-path
   (sh06-resolution-resolve-source-path)
   nio-path
   (.toPath (java.io.File. source-path))
   nofollow
   (into-array
    java.nio.file.LinkOption
    [java.nio.file.LinkOption/NOFOLLOW_LINKS])
   attributes
   (try
    (java.nio.file.Files/readAttributes
     nio-path
     java.nio.file.attribute.BasicFileAttributes
     nofollow)
    (catch
     Exception
     error
     (sh06-resolution-boundary-fail!
      "C5-UNRESOLVED"
      request-source
      :pinned-resolution-source-readable
      source-path
      {:cause-message (.getMessage error)})))
   bytes
   (try
    (java.nio.file.Files/readAllBytes nio-path)
    (catch
     Exception
     error
     (sh06-resolution-boundary-fail!
      "C5-UNRESOLVED"
      request-source
      :pinned-resolution-source-bytes
      source-path
      {:cause-message (.getMessage error)})))
   content-hash
   (str "sha256:" (sha256-bytes-hex bytes))]
  (when-not
   (and
    attributes
    (.isRegularFile attributes)
    (= (.size attributes) (alength bytes)))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    request-source
    :exact-pinned-resolution-source
    {:source-path source-path,
     :source-byte-count (alength bytes),
     :source-content-hash content-hash}
    {}))
  {:source-path source-path,
   :source-text
   (String. bytes java.nio.charset.StandardCharsets/UTF_8),
   :source-byte-count (alength bytes),
   :source-content-hash content-hash}))

(defn
 read-pinned-source!
 [request-source operations]
 (let
  [input
   ^{:line 59, :column 41}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-read-current-source!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-read-current-source!)
   source
   (sh06-resolution-read-current-source! request-source)]
  (when-not
   (=
    [(input :sh06-resolution-expected-source-byte-count)
     (input :sh06-resolution-expected-source-content-hash)]
    ((juxt :source-byte-count :source-content-hash) source))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    request-source
    :exact-pinned-resolution-source
    (dissoc source :source-text)
    {}))
  source))

(defn
 plan-identities
 [plan operations]
 (let
  [input
   ^{:line 59, :column 41}
   (.valAt ^clojure.lang.ILookup operations :input)
   p15-s23-c11-mir-digest
   (.valAt ^clojure.lang.ILookup operations :p15-s23-c11-mir-digest)
   p15-s23-stage2-compiler-artifact-semantic-input
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-compiler-artifact-semantic-input)
   functions
   (:functions plan)
   shapes
   (into
    (sorted-map)
    (map
     (fn
      [[name function]]
      [name (select-keys function [:arity :params])]))
    functions)]
  {:plan-semantic-hash
   (p15-s23-c11-mir-digest
    (p15-s23-stage2-compiler-artifact-semantic-input plan)),
   :functions-semantic-hash (p15-s23-c11-mir-digest functions),
   :function-count (count functions),
   :function-names-hash
   (p15-s23-c11-mir-digest (vec (keys functions))),
   :function-shapes-hash (p15-s23-c11-mir-digest shapes),
   :public-function-hashes
   (into
    (sorted-map)
    (map
     (fn [name] [name (p15-s23-c11-mir-digest (get functions name))]))
    (keys (input :sh06-resolution-public-function-shapes))),
   :public-function-shapes
   (select-keys
    shapes
    (keys (input :sh06-resolution-public-function-shapes)))}))

(defn
 build-plan-binding!
 [request-source operations]
 (let
  [input
   ^{:line 59, :column 41}
   (.valAt ^clojure.lang.ILookup operations :input)
   c-backend-canonical-value
   (.valAt ^clojure.lang.ILookup operations :c-backend-canonical-value)
   c-backend-stage2-plan-emitter-source-rule!
   (.valAt
    ^clojure.lang.ILookup operations
    :c-backend-stage2-plan-emitter-source-rule!)
   p15-s23-stage2-compiler-artifact-plan
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-compiler-artifact-plan)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-plan-identities
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-plan-identities)
   sh06-resolution-read-current-source!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-read-current-source!)
   sha256-hex
   (.valAt ^clojure.lang.ILookup operations :sha256-hex)
   source
   (sh06-resolution-read-current-source! request-source)
   emitter
   (:emitter
    (c-backend-stage2-plan-emitter-source-rule!
     (:source-path source)
     :jvm))
   raw-plan
   (p15-s23-stage2-compiler-artifact-plan
    emitter
    (:source-path source)
    (:source-text source))
   identities
   (sh06-resolution-plan-identities raw-plan)]
  (when-not
   (and
    (= :uniform/stage2-compiler-artifact-plan (:kind raw-plan))
    (true? (:compiler-artifact-plan? raw-plan))
    (= 'uniform.resolution (get-in raw-plan [:module :module]))
    (= :meta (get-in raw-plan [:module :profile]))
    (= :jvm (get-in raw-plan [:module :target]))
    (contains? #{#{} #{:memory/allocate}} (get-in raw-plan [:module :effects]))
    (= #{} (get-in raw-plan [:module :capabilities]))
    (= :safe (get-in raw-plan [:module :safety]))
    (=
     (:source-content-hash source)
     (get-in raw-plan [:source :sha256]))
    (=
     (input :sh06-resolution-public-function-shapes)
     (:public-function-shapes identities)))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    request-source
    :pinned-resolution-plan-and-functions
    identities
    {}))
  (let
   [authenticated-plan-base
    (assoc-in
     (dissoc raw-plan :plan-id)
     [:source :byte-count]
     (:source-byte-count source))
    plan
    (assoc
     authenticated-plan-base
     :plan-id
     (str
      "sha256:"
      (sha256-hex
       (pr-str (c-backend-canonical-value authenticated-plan-base)))))]
   (merge
    source
    identities
    {:executed-by :clojure-stage2-generic-rule-runner,
     :revision-status :development-unadmitted,
     :self-hosted? false,
     :status :complete,
     :artifact :uniform/sh06-current-resolution-plan-binding,
     :semantic-authority :uniform-source,
     :plan plan,
     :compiled-by :clojure-stage0-seed,
     :generic-bridge-residual? true}))))

(defn
 source-key
 [operations]
 (let
  [c-backend-resolve-p15-s23-compiler-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :c-backend-resolve-p15-s23-compiler-source-path)
   p15-s23-stage2-compiler-artifact-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-compiler-artifact-source-path)
   sh06-resolution-resolve-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-source-path)
   sha256-bytes-hex
   (.valAt ^clojure.lang.ILookup operations :sha256-bytes-hex)
   source
   (sh06-resolution-resolve-source-path)
   compiler
   (java.io.File. (c-backend-resolve-p15-s23-compiler-source-path))
   emitter
   (java.io.File. (p15-s23-stage2-compiler-artifact-source-path))
   snapshot
   (fn
    [file]
    [(.getCanonicalPath ^java.io.File file)
     (str
      "sha256:"
      (sha256-bytes-hex
       (java.nio.file.Files/readAllBytes
        (.toPath ^java.io.File file))))])]
  {:source (snapshot (java.io.File. source)),
   :toolchain [(snapshot compiler) (snapshot emitter)]}))

(defn
 binding-current!
 [source-path binding operations]
 (let
  [sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-current-source-key
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-current-source-key)]
  (when-not
   (= (:input-key binding) (sh06-resolution-current-source-key))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    source-path
    :resolution-source-or-toolchain-drift
    (dissoc binding :plan :source-text :reader-invocation)
    {}))
  binding))

(defn
 current-plan-binding!
 [request-source operations]
 (let
  [input
   ^{:line 59, :column 41}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh06-resolution-binding-current!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-binding-current!)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-build-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-build-binding!)
   sh06-resolution-current-source-key
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-current-source-key)]
  (if
   (input :*sh06-resolution-operation-binding*)
   (sh06-resolution-binding-current!
    request-source
    (input :*sh06-resolution-operation-binding*))
   (let [cache-lock (input :sh06-resolution-cached-binding)]
    (locking cache-lock
    (let
     [key
      (sh06-resolution-current-source-key)
      cached
      @(input :sh06-resolution-cached-binding)]
     (when
      (and
       cached
       (not= (:toolchain key) (:toolchain (:input-key cached))))
      (sh06-resolution-boundary-fail!
       "C5-UNRESOLVED"
       request-source
       :resolution-toolchain-drift
       {}
       {}))
     (if
      (= key (:input-key cached))
      cached
      (let
       [binding
        (assoc
         (sh06-resolution-build-binding! request-source)
         :input-key
         key)]
       (when-not
        (= (second (:source key)) (:source-content-hash binding))
        (sh06-resolution-boundary-fail!
         "C5-UNRESOLVED"
         request-source
         :resolution-source-drift
         {}
         {}))
       (sh06-resolution-binding-current! request-source binding)
       (reset! (input :sh06-resolution-cached-binding) binding)
       binding))))))))

(defn
 execute!
 [source-path binding function arguments operations]
 (let
  [p15-s23-stage2-runtime-execute-function
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-runtime-execute-function)
   sh04-syntax-strip-host-metadata
   (.valAt
    ^clojure.lang.ILookup operations
    :sh04-syntax-strip-host-metadata)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)]
  (try
   (sh04-syntax-strip-host-metadata
    (p15-s23-stage2-runtime-execute-function
     {:engine :uniform-sh06-pinned-resolution-runner,
      :compiler-artifact-plan? true}
     (:plan binding)
     function
     (sh04-syntax-strip-host-metadata arguments)))
   (catch
    InterruptedException
    interrupted
    (.interrupt (Thread/currentThread))
    (throw interrupted))
   (catch
    StackOverflowError
    error
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :bounded-resolution-host-stack
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    AssertionError
    error
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :contained-resolution-assertion
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    LinkageError
    error
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :contained-resolution-linkage
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    clojure.lang.ExceptionInfo
    error
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :contained-resolution-runtime-diagnostic
     function
     {:contained-diagnostic (:id (ex-data error))}))
   (catch
    Exception
    error
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :contained-resolution-host-failure
     function
     {:contained-host-error (.getName (class error)),
      :cause-message (.getMessage error)})))))


(defn
 semantic-span
 [span ordinal]
 (merge
  {:ordinal ordinal}
  (select-keys
   (or span {})
   [:byte-start
    :byte-end
    :line-start
    :column-start
    :line-end
    :column-end
    :scalar-start
    :scalar-end])))

(defn
 source-revision-id
 [sh05-artifact operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)]
  (or
   (get-in
    sh05-artifact
    [:uniform-macro-boundary
     :authenticated-sh04-artifact
     :uniform-syntax-boundary
     :reader-source-revision
     :revision-id])
   (get-in
    sh05-artifact
    [:uniform-macro-boundary
     :authenticated-sh04-artifact
     :c2-reader-artifact
     :source-unit-record
     :source-id])
   (reader-canonical-hash
    {:domain :uniform/sh06-upstream-source-revision-v1,
     :syntax-stream-id (:expanded-syntax-stream-id sh05-artifact),
     :macro-trace-id (:macro-expansion-trace-id sh05-artifact)}))))

(defn
 envelope-id
 [sh05-artifact operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)]
  (or
   (get-in
    sh05-artifact
    [:uniform-macro-boundary
     :authenticated-envelope
     :semantic-envelope-id])
   (reader-canonical-hash
    {:domain :uniform/sh06-upstream-envelope-reference-v1,
     :artifact-id (:artifact-id sh05-artifact),
     :syntax-stream-id (:expanded-syntax-stream-id sh05-artifact),
     :macro-trace-id (:macro-expansion-trace-id sh05-artifact)}))))

(defn
 package-record
 [namespace]
 {:name (symbol (str namespace)), :version "workspace"})

(defn
 definition-kind
 [form]
 (let
  [operator
   (when (seq? form) (first form))
   value
   (when (and (seq? form) (> (count form) 2)) (nth form 2))]
  (case
   operator
   defconst
   :compile-time-constant
   defn
   :function
   defmacro
   :macro
   defschema
   :schema
   defprotocol
   :protocol
   def
   (if (and (seq? value) (= 'fn (first value))) :function :var)
   nil)))

(defn
 definition-records
 [module sh05-artifact operations]
 (let
  [sh06-resolution-definition-kind
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-definition-kind)
   sh06-resolution-package
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-package)
   sh06-resolution-semantic-span
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-semantic-span)
   exports
   (set (:exports module))
   module-namespace
   (:module module)
   artifact-id
   (:artifact-id sh05-artifact)]
  (->>
   (:expanded-syntax-stream sh05-artifact)
   (map-indexed
    (fn
     [ordinal syntax]
     (let
      [form
       (:form syntax)
       kind
       (sh06-resolution-definition-kind form)
       declared-name
       (when kind (second form))]
      (when
       (and kind (symbol? declared-name))
       (let
        [simple-name
         (clojure.core/symbol (name declared-name))
         declared-namespace
         (some-> (namespace declared-name) clojure.core/symbol)
         binding-namespace
         (or declared-namespace module-namespace)]
        {:capabilities (vec (sort (:capabilities module))),
         :package (sh06-resolution-package binding-namespace),
         :source-span (:span syntax),
         :name simple-name,
         :target-set [(:target module)],
         :type-ref
         (case
          kind
          :function
          :uniform.type/function
          :macro
          :uniform.syntax/macro
          :schema
          :uniform.type/schema
          :protocol
          :uniform.type/protocol
          :uniform.type/value),
         :definition-artifact-id artifact-id,
         :effects (vec (sort (:effects module))),
         :safety (:safety module),
         :kind kind,
         :semantic-span
         (sh06-resolution-semantic-span (:span syntax) ordinal),
         :definition-syntax-id (:syntax/id syntax),
         :profile-set [(:profile module)],
         :namespace binding-namespace,
         :visibility
         (if
          (or
           (contains? exports declared-name)
           (contains? exports simple-name))
          :public
          :private),
         :binding-class :namespace})))))
   (remove nil?)
   vec)))

(defn
 core-record
 [symbol kind ordinal operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)]
  {:capabilities (if (= symbol 'println) [:io/stdout] []),
   :package {:name 'uniform/core, :version "bootstrap-contract-v1"},
   :source-span {:source "uniform.core", :form-index ordinal},
   :name symbol,
   :target-set (if (= symbol 'CompilerDatum) [:jvm] [:all]),
   :type-ref
   (case
    kind
    :special-form
    :uniform.syntax/special-form
    :type
    :uniform.type/type
    :uniform.type/core-var),
   :definition-artifact-id
   (reader-canonical-hash
    {:domain :uniform/sh06-core-catalog-v1, :catalog-version 1}),
   :effects (if (= symbol 'println) [:io/write] []),
   :safety :safe,
   :kind kind,
   :semantic-span {:catalog :uniform/core, :ordinal ordinal},
   :definition-syntax-id
   (reader-canonical-hash
    {:domain :uniform/sh06-core-binding-syntax-v1,
     :name symbol,
     :kind kind}),
   :profile-set (if (= symbol 'CompilerDatum) [:meta] (vec (sort (input :known-source-profiles)))),
   :namespace 'uniform.core,
   :visibility :public,
   :binding-class :core}))

(defn
 core-records
 [operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   sh06-resolution-core-record
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-core-record)]
  (mapv
   (fn
    [ordinal symbol]
    (sh06-resolution-core-record
     symbol
     (cond
      (contains? (input :sh06-resolution-special-symbols) symbol)
      :special-form
      (contains? (input :sh06-resolution-type-symbols) symbol)
      :type
      :else
      :var)
     ordinal))
   (range)
   (sort (input :sh06-resolution-all-core-symbols)))))

(defn
 request-overrides
 [module]
 (let
  [candidate (get-in module [:metadata :compiler :sh06-request])]
  (if (map? candidate) candidate {})))

(defn
 candidate-for
 [overrides namespace name]
 (first
  (filter
   (fn*
    [p1__152#]
    (and
     (= namespace (:namespace p1__152#))
     (= name (:name p1__152#))))
   (:candidate-bindings overrides))))


(defn
 dependency-record
 [source-path module dependency overrides ordinal operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)
   namespace
   (:module dependency)
   alias
   (:alias dependency)
   referred
   (vec (:refer dependency))
   candidate
   (or
    (first
     (filter
      (fn* [p1__239#] (= namespace (:namespace p1__239#)))
      (:candidate-bindings overrides)))
    {})
   declared-target
   (or (:target candidate) (first (:target-set candidate)))
   targets
   (if declared-target [declared-target] [(:target module)])
   foreign?
   (= :import (:kind dependency))
   semantic-span
   {:dependency-ordinal ordinal, :namespace namespace, :alias alias}]
  {:capabilities
   (vec
    (sort (or (:capabilities candidate) (:capabilities dependency)))),
   :source-span (source-span source-path 0),
   :foreign-record-complete?
   (if
    foreign?
    (and
     (symbol? namespace)
     (symbol? alias)
     (some? (:boundary dependency)))
    true),
   :boundary
   (or
    (:boundary dependency)
    (when (= :core (:profile dependency)) :pure-core-api)),
   :targets targets,
   :alias alias,
   :effects (vec (sort (:effects dependency))),
   :safety (if foreign? :boundary-checked :safe),
   :kind (if foreign? :foreign :namespace),
   :semantic-span semantic-span,
   :namespace namespace,
   :visibility
   (or (:visibility candidate) (:visibility dependency) :public),
   :profile (or (:profile dependency) (:profile module)),
   :dependency-artifact-id
   (reader-canonical-hash
    {:domain :uniform/sh06-dependency-artifact-v1,
     :namespace namespace,
     :profile (:profile dependency),
     :targets targets,
     :boundary (:boundary dependency)}),
   :refer referred}))

(defn
 import-records
 [source-path module overrides operations]
 (let
  [sh06-resolution-dependency-record
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-dependency-record)]
  (mapv
   (fn
    [ordinal dependency]
    (sh06-resolution-dependency-record
     source-path
     module
     dependency
     overrides
     ordinal))
   (range)
   (concat (:requires module) (:imports module)))))

(defn
 import-binding-records
 [_module imports overrides operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-package
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-package)]
  (vec
   (mapcat
    (fn
     [ordinal dependency]
     (let
      [explicit
       (filter
        (fn*
         [p1__240#]
         (= (:namespace dependency) (:namespace p1__240#)))
        (:candidate-bindings overrides))
       names
       (distinct (concat (:refer dependency) (map :name explicit)))
       candidates-by-name
       (group-by :name explicit)]
      (map-indexed
       (fn
        [name-ordinal name]
        (let
         [candidate (first (get candidates-by-name name))]
         {:capabilities
          (or
           (some-> candidate :capabilities vec)
           (:capabilities dependency)),
          :package (sh06-resolution-package (:namespace dependency)),
          :source-span (:source-span dependency),
          :name name,
          :target-set
          (or
           (some-> candidate :target-set vec)
           (:targets dependency)),
          :type-ref
          (if
           (= :foreign (:kind dependency))
           :uniform.interop/foreign-value
           :uniform.type/imported-var),
          :definition-artifact-id (:dependency-artifact-id dependency),
          :effects (:effects dependency),
          :safety (:safety dependency),
          :kind (if (= :foreign (:kind dependency)) :foreign :var),
          :semantic-span
          {:dependency-ordinal ordinal,
           :binding-ordinal name-ordinal,
           :namespace (:namespace dependency),
           :name name},
          :definition-syntax-id
          (reader-canonical-hash
           {:domain :uniform/sh06-import-binding-syntax-v1,
            :dependency-id (:dependency-artifact-id dependency),
            :name name}),
          :profile-set [(:profile dependency)],
          :namespace (:namespace dependency),
          :visibility
          (or
           (:visibility candidate)
           (:visibility dependency)
           :public),
          :binding-class :import}))
       names)))
    (range)
    imports))))

(defn
 explicit-candidate-records
 [module sh05-artifact overrides operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-package
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-package)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)
   existing-import-names
   (set (mapcat :refer (concat (:requires module) (:imports module))))]
  (->>
   (:candidate-bindings overrides)
   (remove
    (fn*
     [p1__241#]
     (contains? existing-import-names (:name p1__241#))))
   (map-indexed
    (fn
     [ordinal candidate]
     {:capabilities (vec (or (:capabilities candidate) [])),
      :package
      (sh06-resolution-package
       (or (:namespace candidate) (:module module))),
      :source-span (source-span (:source-path module) 0),
      :name (:name candidate),
      :target-set
      (vec (or (:target-set candidate) [(:target module)])),
      :type-ref :uniform.type/value,
      :definition-artifact-id
      (reader-canonical-hash
       {:domain :uniform/sh06-explicit-candidate-artifact-v1,
        :owner-artifact-id (:artifact-id sh05-artifact),
        :ordinal ordinal,
        :candidate candidate}),
      :effects (vec (or (:effects candidate) [])),
      :safety :safe,
      :kind (or (:kind candidate) :var),
      :semantic-span
      {:explicit-candidate ordinal,
       :name (:name candidate),
       :namespace (:namespace candidate)},
      :definition-syntax-id
      (reader-canonical-hash
       {:domain :uniform/sh06-explicit-candidate-v1,
        :ordinal ordinal,
        :candidate candidate}),
      :profile-set [(or (:profile candidate) (:profile module))],
      :namespace (or (:namespace candidate) (:module module)),
      :visibility (or (:visibility candidate) :public),
      :binding-class :namespace}))
   vec)))


(defn
 match-pattern-binding-paths
 [pattern path operations]
 (let
  [sh06-match-pattern-binding-paths
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-match-pattern-binding-paths)]
  (cond
   (and (symbol? pattern) (not= '_ pattern) (not= '& pattern))
   [{:name pattern, :path path}]
   (vector? pattern)
   (vec
    (mapcat
     (fn
      [index item]
      (sh06-match-pattern-binding-paths item (conj path index)))
     (range)
     pattern))
   (map? pattern)
   (vec
    (mapcat
     (fn
      [index [key child]]
      (if
       (= :when key)
       []
       (sh06-match-pattern-binding-paths
        child
        (conj path (inc (* 2 index))))))
     (range)
     pattern))
   :else
   [])))

(defn
 fixed-vector-pattern?
 [pattern operations]
 (let
  [sh06-fixed-vector-pattern?
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-fixed-vector-pattern?)]
  (cond
   (vector? pattern)
   (every? sh06-fixed-vector-pattern? pattern)
   (map? pattern)
   (and
    (not (contains? pattern :when))
    (every? keyword? (keys pattern))
    (every? sh06-fixed-vector-pattern? (vals pattern)))
   (symbol? pattern)
   (not= '& pattern)
   :else
   (or
    (nil? pattern)
    (true? pattern)
    (false? pattern)
    (number? pattern)
    (char? pattern)
    (string? pattern)
    (keyword? pattern)
    (and
     (seq? pattern)
     (= 2 (count pattern))
     (= 'quote (first pattern))
     (symbol? (second pattern)))))))

(defn
 unique-match-binding-paths
 [pattern path operations]
 (let
  [sh06-match-pattern-binding-paths
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-match-pattern-binding-paths)
   binding-paths
   (sh06-match-pattern-binding-paths pattern path)
   names
   (mapv :name binding-paths)]
  (when (= (count names) (count (set names))) binding-paths)))

(defn
 let-loop-binding-paths
 [pattern path]
 (if
  (vector? pattern)
  (:bindings
   (letfn
    [(walk
      [value current-path state]
      (cond
       (vector? value)
       (reduce-kv
        (fn
         [next-state index item]
         (walk item (conj current-path index) next-state))
        state
        value)
       (and
        (symbol? value)
        (not= '_ value)
        (not= '& value)
        (not (contains? (:seen state) value)))
       (->
        state
        (update :seen conj value)
        (update :bindings conj {:name value, :path current-path}))
       :else
       state))]
    (walk pattern path {:seen #{}, :bindings []})))
  (if (symbol? pattern) [{:name pattern, :path path}] [])))

(defn
 dependency-edges
 [source-path module imports overrides operations]
 (let
  [source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)
   base
   (mapv
    (fn
     [ordinal dependency]
     {:from (:module module),
      :to (:namespace dependency),
      :kind (:kind dependency),
      :boundary (:boundary dependency),
      :semantic-span {:dependency-edge ordinal},
      :source-span (:source-span dependency)})
    (range)
    imports)
   explicit
   (get-in overrides [:module-graph :edges])]
  (vec
   (distinct
    (concat
     base
     (map-indexed
      (fn
       [ordinal edge]
       (let
        [[from to] (when (vector? edge) edge)]
        {:from (or (:from edge) from),
         :to (or (:to edge) to),
         :kind (or (:kind edge) :namespace),
         :boundary (:boundary edge),
         :semantic-span {:explicit-edge ordinal},
         :source-span (source-span source-path 0)}))
      explicit))))))

(defn- c2-unwrap-non-type-wrapper
  [forms-by-id form]
  (loop [cur form seen #{}]
    (if (or (nil? cur) (contains? seen (:form-id cur)))
      cur
      (if (= :metadata-wrapper (:kind cur))
        (let [children (mapv forms-by-id (:children cur))
              meta-form (first children)
              target (second children)]
          (if (or (contains? #{:symbol :list} (:kind meta-form))
                  (and (= :map (:kind meta-form))
                       (some #(= :type (:value %)) (take-nth 2 (map forms-by-id (:children meta-form))))))
            cur
            (recur target (conj seen (:form-id cur)))))
        cur))))

(defn- c2-metadata-type-value
  [forms-by-id form]
  (let [wrapped (c2-unwrap-non-type-wrapper forms-by-id form)]
    (when (= :metadata-wrapper (:kind wrapped))
      (let [children (mapv forms-by-id (:children wrapped))
            meta-form (first children)
            target (c2-unwrap-non-type-wrapper forms-by-id (second children))
            type-form
            (cond
              (contains? #{:symbol :list} (:kind meta-form)) meta-form
              (= :map (:kind meta-form))
              (let [kv-forms (mapv forms-by-id (:children meta-form))]
                (some (fn [[k v]] (when (= :type (:value k)) v))
                      (partition 2 kv-forms)))
              :else nil)]
        (when type-form
          {:wrapper wrapped
           :type-form type-form
           :type-value (:value type-form)
           :target target})))))

(defn- c2-collect-fn-annotations
  [forms-by-id root-form-id expanded-form]
  (if-let [root (c2-unwrap-non-type-wrapper forms-by-id (get forms-by-id root-form-id))]
    (let [annotations (atom {})
          collect-params
          (fn [params-vec-form]
            (let [children (mapv forms-by-id (:children params-vec-form))]
              (into {}
                    (keep-indexed
                     (fn [i ch]
                       (when-let [ann (c2-metadata-type-value forms-by-id ch)]
                         [i (:type-value ann)]))
                     children))))]
      (letfn [(walk-c2 [c2-node val path]
                (let [c2-node (c2-unwrap-non-type-wrapper forms-by-id c2-node)
                      children (mapv forms-by-id (:children c2-node))]
                  (cond
                    (and (= :list (:kind c2-node))
                         (seq? val)
                         (= 'fn (first val)))
                    (let [named? (symbol? (second val))
                          pidx (if named? 2 1)
                          pnode (nth children pidx nil)
                          ret-ann (c2-metadata-type-value forms-by-id pnode)
                          pvec (if ret-ann (:target ret-ann) (c2-unwrap-non-type-wrapper forms-by-id pnode))
                          ptypes (if pvec (collect-params pvec) {})]
                      (when (or ret-ann (seq ptypes))
                        (swap! annotations assoc path {:return-type (:type-value ret-ann)
                                                       :param-types ptypes}))
                      (loop [i (int (inc pidx))
                             vs (drop (inc pidx) val)]
                        (when (and (< i (count children)) vs)
                          (walk-c2 (nth children i) (first vs) (conj path i))
                          (recur (inc i) (next vs)))))

                    (and (coll? val) (= :vector (:kind c2-node)))
                    (dotimes [i (min (count children) (count val))]
                      (walk-c2 (nth children i) (nth val i nil) (conj path i)))

                    (and (seq? val) (= :list (:kind c2-node)))
                    (loop [i 0
                           vs (seq val)]
                      (when (and (< i (count children)) vs)
                        (walk-c2 (nth children i) (first vs) (conj path i))
                        (recur (inc i) (next vs))))

                    :else nil)))]
        (if (and (= :list (:kind root))
                 (seq? (:value root))
                 (= 'defn (first (:value root)))
                 (seq? expanded-form)
                 (= 'def (first expanded-form)))
          (let [children (mapv forms-by-id (:children root))
                name-ann (c2-metadata-type-value forms-by-id (nth children 1 nil))
                params-ann (c2-metadata-type-value forms-by-id (nth children 2 nil))]
            (when (and name-ann params-ann)
              (throw (ex-info "defn cannot specify return type on both function name and parameter vector"
                              {:id "L4-MACRO-NOT-SYNTAX" :form (:value root)})))
            (let [ret-ann (or name-ann params-ann)
                  pvec (if params-ann
                         (:target params-ann)
                         (c2-unwrap-non-type-wrapper forms-by-id (nth children 2 nil)))
                  ptypes (if pvec (collect-params pvec) {})
                  fn-val (nth expanded-form 2 nil)]
              (when (or ret-ann (seq ptypes))
                (swap! annotations assoc [2] {:return-type (:type-value ret-ann)
                                              :param-types ptypes}))
              (doseq [i (range 3 (count children))]
                (walk-c2 (nth children i) (nth fn-val (- i 1) nil) [2 (- i 1)]))))
          (walk-c2 root expanded-form []))
        @annotations))
    {}))

(defn- defn-transfer-counts [sh05]
  (frequencies (keep #(when (= 'defn (:macro %)) (:output-syntax-id %))
                     (:macro-expansion-trace sh05))))

(defn- selected-symbols
  "Map unchanged R2 inputs to C5 walk paths. The C4 defn recipe introduces
   def and fn, but transfers each body occurrence to [2 (dec index)].
   Never search for a symbol by value or infer order from a host map."
  [transfers forms-by-id syntax]
  (let [owner (:span syntax)
        root (c2-unwrap-non-type-wrapper forms-by-id (get forms-by-id (get-in syntax [:source :form-id])))
        form (:form syntax)
        source-id (get-in owner [:primary :file])
        locations (volatile! {})]
    (letfn [(record! [node value path]
              (let [span (uniform.syntax/semantic-span (:span node) source-id {})]
                (vswap! locations assoc path
                        {:symbol value
                         :span {:primary span
                                :all (into [span] (remove #{span}) (:all owner))
                                :reader-occurrence {:form-id (:form-id node)
                                                    :expanded-path path
                                                    :owner-span owner}}})))
            (visit-params! [node value name-ann slot]
              ;; The defn recipe moves a return annotation on the name to
              ;; the parameter vector. Use the same wrapper paths as C6.
              (let [ret (or name-ann (c2-metadata-type-value forms-by-id node))
                    params (if (and ret (nil? name-ann))
                             (:target ret)
                             (c2-unwrap-non-type-wrapper forms-by-id node))
                    params-path (if ret (conj slot 1) slot)]
                (when (and (= :vector (:kind params)) (= value (:value params)))
                  (when ret
                    (visit! (:type-form ret) (:type-value ret) (conj slot 0)))
                  (doseq [[i id] (map-indexed vector (:children params))]
                    (when-let [ann (c2-metadata-type-value forms-by-id (get forms-by-id id))]
                      (visit! (:type-form ann) (:type-value ann) (conj params-path i 0)))))))
            (visit! [node value path]
              (let [children (:children node)]
                (cond
                  (= :metadata-wrapper (:kind node))
                  (visit! (get forms-by-id (second children)) value path)

                  (= :symbol (:kind node))
                  (when (= value (:value node))
                    (record! node value path))

                  (or (and (= :list (:kind node)) (seq? value))
                      (and (= :vector (:kind node)) (vector? value)))
                  (when (= (count value) (count children))
                    (let [f (when (seq? value) (first value))
                          pidx (when (contains? '#{fn defn} f)
                                 (if (symbol? (second value)) 2 1))]
                      (doseq [[i item] (map-indexed vector value)]
                        (let [child (get forms-by-id (get children i))]
                          (if (= i pidx)
                            (visit-params! child item
                                           (when (= 'defn f)
                                             (c2-metadata-type-value forms-by-id (get forms-by-id (get children 1))))
                                           (conj path i))
                            (visit! child item (conj path i)))))))

                  (#{:map :set} (:kind node))
                  (let [edges (uniform.reader/ordered-occurrences value)]
                    (when (and (vector? edges)
                               (= children (mapv :child-form-id edges)))
                      (doseq [[i edge] (map-indexed vector edges)]
                        (visit! (get forms-by-id (get children i)) (:value edge) (conj path i))))))))]
      (when (and root source-id)
        (cond
          (and (not-any? #(= :generated (:kind %)) (:origin syntax))
               (= (:value root) form))
          (visit! root form [])

          (and (= :list (:kind root)) (= 'defn (first (:value root)))
               (seq? form) (= 'def (first form)) (= 3 (count form))
               (= 1 (get transfers (:syntax/id syntax))))
          (let [function (nth form 2)]
            (when (and (seq? function) (= 'fn (first function))
                       (= (second form) (second (:value root)))
                       (= (next function) (nnext (:value root))))
              (visit-params! (get forms-by-id (get (:children root) 2)) (second function)
                             (c2-metadata-type-value forms-by-id (get forms-by-id (get (:children root) 1)))
                             [2 1])
              (doseq [[i body] (map-indexed vector (drop 2 function))]
                (visit! (get forms-by-id (get (:children root) (+ 3 i))) body [2 (+ 2 i)]))))))
      @locations)))

(defn- selected-symbol-span [syntax symbol path]
  (let [entry (get (:sh06/selected-symbols syntax) path)]
    (if (= symbol (:symbol entry)) (:span entry) (:span syntax))))

(let
 [semantic-late-sh06-resolution-analysis-inputs-parameter-names
  (fn
   [parameters]
   (loop
    [remaining
     (seq (if (sequential? parameters) parameters []))
     names
     []]
    (if
     (empty? remaining)
     names
     (let
      [item (first remaining)]
      (cond
       (= item '&)
       (recur (next remaining) names)
       (symbol? item)
       (recur (next remaining) (conj names (with-meta item nil)))
       :else
       (recur (next remaining) names))))))
  semantic-late-sh06-resolution-analysis-inputs-make-traversal
  (fn
   [parameter-names add-reference! add-scope! operations]
   (let
    [sh06-fixed-vector-pattern?
     (.valAt
      ^clojure.lang.ILookup operations
      :sh06-fixed-vector-pattern?)
     sh06-let-loop-binding-paths
     (.valAt
      ^clojure.lang.ILookup operations
      :sh06-let-loop-binding-paths)
     sh06-unique-match-binding-paths
     (.valAt
      ^clojure.lang.ILookup operations
      :sh06-unique-match-binding-paths)]
    (letfn
     [(meta-type
       [value]
       (when-let [m (meta value)] (or (:type m) (:tag m))))
      (ordered-collection-values
       [value kind]
       (let [m (meta value)
             sidecar-present?
             (and (map? m)
                  (or (contains? m :uniform.reader/ordered-occurrences)
                      (contains? m :uniform.macro-expansion/node-id)
                      (contains? m :uniform.reader/form-id)))
             parent (or (:uniform.macro-expansion/node-id m) (:uniform.reader/form-id m))
             occurrences
             (when sidecar-present?
               (uniform.reader/ordered-occurrences value))
             values (when (vector? occurrences) (mapv :value occurrences))
             ;; The host projection coalesces equal expressions. Only the
             ;; child identities must be distinct. Static duplicate admission
             ;; belongs to expansion, before this reference walk.
             valid?
             (and (some? parent) (vector? occurrences)
                  (= (count occurrences) (count (into #{} (map :child-form-id) occurrences)))
                  (every? true?
                          (map-indexed
                           (fn [ordinal edge]
                             (and (map? edge) (contains? edge :value)
                                  (= ordinal (:ordinal edge))
                                  (= [parent ordinal] (:occurrence-id edge))
                                  (some? (:child-form-id edge))
                                  (= (:child-form-id edge)
                                     (or (:expanded-node-id edge) (:form-id edge)))
                                  (case kind
                                    :map (and (= (if (even? ordinal) :map-key :map-value)
                                                 (:role edge))
                                              (= (quot ordinal 2) (:pair-ordinal edge)))
                                    :set (= :set-item (:role edge)))))
                           occurrences))
                  (case kind
                    :map (and (even? (count values))
                              (= (into {} (map vec (partition 2 values))) value))
                    :set (= (set values) value)))]
         (when (and sidecar-present? (not valid?))
           (throw (ex-info "reader collection occurrence sidecar is malformed"
                           {:id "C2-HASH" :reason :invalid-ordered-occurrences
                            :collection-kind kind})))
         (if sidecar-present?
           values
           (case kind
             :map (vec (mapcat identity value))
             :set (vec value)))))
      (walk-type-form
       [type scope-chain syntax path]
       (when (some? type)
         (if (symbol? type)
           (walk-at (with-meta type nil) scope-chain syntax :type path)
           (when (and (seq? type) (= 2 (count type)) (every? symbol? type))
             (doseq [[i item] (map-indexed vector type)]
               (walk-at (with-meta item nil) scope-chain syntax :type (conj path i)))))))
      (walk-types
       [parameters fn-ann scope-chain syntax slot ret-type]
       (let [ptypes (:param-types fn-ann)
             params-path (if (some? ret-type) (conj slot 1) slot)]
         (walk-type-form ret-type scope-chain syntax (conj slot 0))
         (doseq [[idx param] (map-indexed vector (if (sequential? parameters) parameters []))]
           (let [t (or (get ptypes idx) (meta-type param))]
             (walk-type-form t scope-chain syntax (conj params-path idx 0))))))
      (walk-at
       [value scope-chain syntax position path]
       (cond
        (symbol? value)
        (add-reference!
         (with-meta value nil)
         scope-chain
         syntax
         position
         (selected-symbol-span syntax value path))
        (seq? value)
        (let
         [operator (first value)]
         (cond
          (= operator 'quote)
          (add-reference!
           'quote
           scope-chain
           syntax
           :operator
           (:span syntax))
          (contains? '#{syntax-quote} operator)
          (add-reference!
           operator
           scope-chain
           syntax
           :operator
           (:span syntax))
          (contains? '#{defconst def} operator)
          (do
           (add-reference!
            operator
            scope-chain
            syntax
            :operator
            (:span syntax))
           (doseq
            [[idx item] (map-indexed vector (drop 2 value))]
            (walk-at item scope-chain syntax :expression (conj path (+ 2 idx)))))
          (= operator 'defn)
          (let
           [fn-name (second value)
            parameters (nth value 2 [])
            names (parameter-names parameters)
            scope-id (add-scope! (:syntax/id syntax) (first scope-chain) names (:span syntax))
            nested (cons scope-id scope-chain)
            fn-ann (get-in syntax [:sh06/fn-type-annotations path])
            name-ret (meta-type fn-name)
            params-ret (or (:return-type fn-ann) (meta-type parameters))
            _ (when (and (some? name-ret) (some? params-ret))
                (throw (ex-info "defn cannot specify return type on both function name and parameter vector"
                                {:id "L4-MACRO-NOT-SYNTAX" :form value})))
            ret-type (or name-ret params-ret)]
           (add-reference! 'defn scope-chain syntax :operator (:span syntax))
           (walk-types parameters fn-ann nested syntax (conj path 2) ret-type)
           (doseq [[idx item] (map-indexed vector (drop 3 value))]
             (walk-at item nested syntax :expression (conj path (+ 3 idx)))))
          (= operator 'fn)
          (let
           [named? (symbol? (second value))
            pidx (if named? 2 1)
            parameters (nth value pidx [])
            body (drop (inc pidx) value)
            names (cond-> (parameter-names parameters)
                    named? (conj (with-meta (second value) nil)))
            scope-id (add-scope! (:syntax/id syntax) (first scope-chain) names (:span syntax))
            nested (cons scope-id scope-chain)
            fn-ann (get-in syntax [:sh06/fn-type-annotations path])
            ret-type (or (:return-type fn-ann) (meta-type parameters))]
           (add-reference! 'fn scope-chain syntax :operator (:span syntax))
           (walk-types parameters fn-ann nested syntax (conj path pidx) ret-type)
           (doseq [[idx item] (map-indexed vector body)]
             (walk-at item nested syntax :expression (conj path (+ (inc pidx) idx)))))
          (= operator 'match)
          (do
           (add-reference!
            'match
            scope-chain
            syntax
            :operator
            (:span syntax))
           (when-let
            [scrutinee (second value)]
            (walk-at scrutinee scope-chain syntax :expression (conj path 1)))
           (doseq
            [[pair-idx [pattern branch]] (map-indexed vector (partition 2 (drop 2 value)))]
            (let [branch-path (conj path (+ 2 (* 2 pair-idx) 1))]
              (cond
               (and (symbol? pattern) (not= '_ pattern))
               (let
                [scope-id
                 (add-scope!
                  (:syntax/id syntax)
                  (first scope-chain)
                  [pattern]
                  (:span syntax))]
                (walk-at
                 branch
                 (cons scope-id scope-chain)
                 syntax
                 :expression
                 branch-path))
               (and
                (or (vector? pattern) (map? pattern))
                (sh06-fixed-vector-pattern?
                 (if (map? pattern) (dissoc pattern :when) pattern)))
               (when-let
                [binding-paths
                 (sh06-unique-match-binding-paths pattern [])]
                (if
                 (empty? binding-paths)
                 (do
                  (when
                   (and (map? pattern) (contains? pattern :when))
                   (walk-at
                    (:when pattern)
                    scope-chain
                    syntax
                    :expression
                    (conj path (+ 2 (* 2 pair-idx)))))
                  (walk-at branch scope-chain syntax :expression branch-path))
                 (let
                  [scope-id
                   (add-scope!
                    (:syntax/id syntax)
                    (first scope-chain)
                    (mapv :name binding-paths)
                    (:span syntax))]
                  (when
                   (and (map? pattern) (contains? pattern :when))
                   (walk-at
                    (:when pattern)
                    (cons scope-id scope-chain)
                    syntax
                    :expression
                    (conj path (+ 2 (* 2 pair-idx)))))
                  (walk-at
                   branch
                   (cons scope-id scope-chain)
                   syntax
                   :expression
                   branch-path))))
               (or
                (= '_ pattern)
                (nil? pattern)
                (true? pattern)
                (false? pattern)
                (number? pattern)
                (char? pattern)
                (string? pattern)
                (keyword? pattern)
                (and
                 (seq? pattern)
                 (= 2 (count pattern))
                 (= 'quote (first pattern))
                 (symbol? (second pattern))))
               (walk-at branch scope-chain syntax :expression branch-path)
               :else
               nil))))
          (= operator 'try)
          (do
           (add-reference!
            'try
            scope-chain
            syntax
            :operator
            (:span syntax))
           (doseq
            [[item-idx item] (map-indexed vector (rest value))]
            (let [item-path (conj path (inc item-idx))]
              (cond
               (and (seq? item) (= 'catch (first item)))
               (do
                (add-reference!
                 'catch
                 scope-chain
                 syntax
                 :operator
                 (:span syntax))
                (when-let
                 [error-type (second item)]
                 (walk-at error-type scope-chain syntax :type (conj item-path 1)))
                (let
                 [binding-name (nth item 2 nil)]
                 (when
                  (symbol? binding-name)
                  (let
                   [scope-id
                    (add-scope!
                     (:syntax/id syntax)
                     (first scope-chain)
                     [binding-name]
                     (:span syntax))
                    nested
                    (cons scope-id scope-chain)]
                   (doseq
                    [[hidx handler-form] (map-indexed vector (drop 3 item))]
                    (walk-at
                     handler-form
                     nested
                     syntax
                     :expression
                     (conj item-path (+ 3 hidx))))))))
               (and (seq? item) (= 'finally (first item)))
               (do
                (add-reference!
                 'finally
                 scope-chain
                 syntax
                 :operator
                 (:span syntax))
                (doseq
                 [[cidx cleanup-form] (map-indexed vector (rest item))]
                 (walk-at
                  cleanup-form
                  scope-chain
                  syntax
                  :expression
                  (conj item-path (inc cidx)))))
               :else
               (walk-at item scope-chain syntax :expression item-path)))))
          (contains? '#{let loop} operator)
          (let
           [binding-vector
            (second value)
            pairs
            (if
             (vector? binding-vector)
             (partition 2 binding-vector)
             [])
            _
            (add-reference!
             operator
             scope-chain
             syntax
             :operator
             (:span syntax))
            nested
            (loop
             [remaining pairs idx 0 active-scope-chain scope-chain]
             (if
              (empty? remaining)
              active-scope-chain
              (let
               [[binding-pattern initializer]
                (first remaining)
                _
                (walk-at
                 initializer
                 active-scope-chain
                 syntax
                 :expression
                 (conj path 1 (+ 1 (* 2 idx))))
                binding-paths
                (sh06-let-loop-binding-paths binding-pattern [])
                next-scope-chain
                (if
                 (or
                  (symbol? binding-pattern)
                  (vector? binding-pattern))
                 (let
                  [scope-id
                   (add-scope!
                    (:syntax/id syntax)
                    (first active-scope-chain)
                    (mapv :name binding-paths)
                    (:span syntax))]
                  (cons scope-id active-scope-chain))
                 active-scope-chain)]
               (recur (next remaining) (inc idx) next-scope-chain))))]
           (doseq
            [[idx item] (map-indexed vector (drop 2 value))]
            (walk-at item nested syntax :expression (conj path (+ 2 idx)))))
          :else
          (doseq
           [[index item] (map-indexed vector value)]
           (walk-at
            item
            scope-chain
            syntax
            (if (zero? index) :operator position)
            (conj path index)))))
        (or (map? value) (set? value))
        (doseq
         [[index item] (map-indexed vector (ordered-collection-values value (if (map? value) :map :set)))]
         (walk-at item scope-chain syntax :expression
                  (if (:sh06/selected-symbols syntax) (conj path index) [])))
        (coll? value)
        (doseq
         [[index item] (map-indexed vector value)]
         (walk-at item scope-chain syntax position (conj path index)))
        :else
        nil))
      (walk-form
       [value scope-chain syntax position]
       (walk-at value scope-chain syntax position []))]
     walk-form)))]
 (defn
  analysis-inputs
  [_module sh05-artifact overrides operations]
  (let
   [reader-canonical-hash
    (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
    sh06-resolution-semantic-span
    (.valAt
     ^clojure.lang.ILookup operations
     :sh06-resolution-semantic-span)
    scopes
    (atom [])
    references
    (atom [])
    next-scope
    (atom 0)
    next-reference
    (atom 0)
    shadow-forbidden
    (set (get-in overrides [:shadow-policy :forbidden]))
    add-reference!
    (fn
     [symbol scope-chain syntax position span]
     (when
      (symbol? symbol)
      (let
       [ordinal
        (swap! next-reference inc)
        namespace-part
        (namespace symbol)
        simple-name
        (clojure.core/symbol (name symbol))]
       (swap!
        references
        conj
        {:syntax-id
         (reader-canonical-hash
          {:domain :uniform/sh06-reference-syntax-v1,
           :owner-syntax-id (:syntax/id syntax),
           :ordinal ordinal,
           :symbol symbol,
           :position position}),
         :symbol symbol,
         :qualifier
         (when namespace-part (clojure.core/symbol namespace-part)),
         :name simple-name,
         :position position,
         :scope-chain (vec scope-chain),
         :semantic-span (sh06-resolution-semantic-span span ordinal),
         :source-span span}))))
    add-scope!
    (fn
     [owner-syntax-id parent-scope-id local-names span]
     (let
      [ordinal
       (swap! next-scope inc)
       scope-id
       (reader-canonical-hash
        {:domain :uniform/sh06-lexical-scope-v1,
         :owner-syntax-id owner-syntax-id,
         :ordinal ordinal,
         :parent-scope-id parent-scope-id})
       bindings
       (mapv
        (fn
         [binding-ordinal name]
         {:name name,
          :kind :local,
          :semantic-span
          {:scope-ordinal ordinal, :binding-ordinal binding-ordinal},
          :source-span span,
          :binding-syntax-id
          (reader-canonical-hash
           {:domain :uniform/sh06-local-binding-v1,
            :scope-id scope-id,
            :ordinal binding-ordinal,
            :name name}),
          :allow-shadow? (not (contains? shadow-forbidden name))})
        (range)
        local-names)]
      (swap!
       scopes
       conj
       {:scope-id scope-id,
        :parent-scope-id parent-scope-id,
        :owner-syntax-id owner-syntax-id,
        :bindings bindings})
      scope-id))
    walk-form
    (semantic-late-sh06-resolution-analysis-inputs-make-traversal
     semantic-late-sh06-resolution-analysis-inputs-parameter-names
     add-reference!
     add-scope!
     operations)
    c2 (get-in sh05-artifact [:uniform-macro-boundary :authenticated-sh04-artifact :c2-reader-artifact])
    transfers (when (= :r2 (get-in c2 [:reader-selection :reader-revision]))
                (defn-transfer-counts sh05-artifact))
    c2-form-tree (:form-tree c2)
    c2-forms-by-id
    (when (seq c2-form-tree)
      (into {} (map (juxt :form-id identity)) c2-form-tree))]
   (doseq
    [syntax (:expanded-syntax-stream sh05-artifact)]
    (let
     [form (:form syntax)
      fn-annotations (when (and c2-forms-by-id (get-in syntax [:source :form-id]))
                       (c2-collect-fn-annotations c2-forms-by-id (get-in syntax [:source :form-id]) form))
      annotated-syntax (cond-> syntax
                         (seq fn-annotations) (assoc :sh06/fn-type-annotations fn-annotations)
                         transfers (assoc :sh06/selected-symbols
                                          (selected-symbols transfers c2-forms-by-id syntax)))]
     (when-not
      (and (seq? form) (= 'ns (first form)))
      (walk-form form [] annotated-syntax :expression))))
   {:lexical-scopes @scopes, :references @references})))


(defn
 product-projections
 [analysis operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-order-compatibility
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-order-compatibility)
   graph (:dependency-graph analysis)
   compatibility-resolutions
   (mapv
    (fn*
     [p1__239#]
     (assoc
      p1__239#
      :resolution-kind
      (sh06-resolution-order-compatibility
       (:resolution-order p1__239#))))
    (:resolution-table analysis))]
  {:resolution-table compatibility-resolutions,
   :incremental-invalidation-keys
   {:artifact :uniform/c5-incremental-invalidation-keys,
    :status :stable,
    :inputs (:incremental-invalidation-inputs analysis),
    :invalidation-id
    (reader-canonical-hash
     {:domain :uniform/sh06-invalidation-identity-v2,
      :inputs (:incremental-invalidation-inputs analysis),
      :dependency-graph-id
      (reader-canonical-hash
       {:domain :uniform/sh06-dependency-graph-v1
        :nodes (:nodes graph)
        :edges (mapv #(dissoc % :source-span) (:edges graph))})})},
   :import-export-table
   {:artifact :uniform/c5-import-export-table,
    :status :complete,
    :imports (:dependency-records analysis),
    :exports (:exports analysis)},
   :dependency-graph
   (assoc
    graph
    :artifact
    :uniform/c5-module-dependency-graph
    :status
    :complete),
   :binding-table
   {:artifact :uniform/c5-binding-table,
    :status :complete,
    :bindings (:binding-table analysis),
    :resolution-table compatibility-resolutions},
   :cross-profile-edge-report
   {:artifact :uniform/c5-cross-profile-edge-report,
    :status :complete,
    :records (:cross-profile-edge-report analysis)},
   :lexical-scope-graph
   {:artifact :uniform/c5-lexical-scope-graph,
    :status :complete,
    :scopes (:lexical-scope-graph analysis)},
   :alias-table
   {:artifact :uniform/c5-alias-table,
    :status :complete,
    :aliases (:alias-table analysis)},
   :namespace-analysis
   (assoc analysis :artifact :uniform/namespace-analysis)}))

(defn
 identity-chunks
 [values operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)]
  (mapv
   (fn
    [chunk-index chunk]
    {:chunk-index chunk-index,
     :entry-count (count chunk),
     :chunk-id
     (reader-canonical-hash
      {:domain :uniform/sh06-resolution-identity-chunk-v1,
       :chunk-index chunk-index,
       :entries (vec chunk)})})
   (range)
   (partition-all 16 values))))

(defn
 product-identity-chunks
 [artifact operations]
 (let
  [sh06-resolution-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-identity-chunks)]
  {:binding-id-chunks
   (sh06-resolution-identity-chunks
    (mapv :binding-id (get-in artifact [:binding-table :bindings]))),
   :resolution-chunks
   (sh06-resolution-identity-chunks
    (mapv
     (fn* [p1__240#] (dissoc p1__240# :source-span))
     (:resolution-table artifact)))}))

(defn
 artifact-identity-input-with-chunks
 [artifact chunks operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   graph (:dependency-graph artifact)]
  {:task (:task artifact),
   :upstream-syntax-stream-id
   (get-in artifact [:sh05-macro-artifact :expanded-syntax-stream-id]),
   :analysis-artifact-id
   (get-in
    artifact
    [:uniform-resolution-boundary :resolved-analysis :artifact-id]),
   :invalidation-id
   (get-in artifact [:incremental-invalidation-keys :invalidation-id]),
   :source-revision-id
   (get-in
    artifact
    [:uniform-resolution-boundary
     :authenticated-resolution-request
     :module
     :source-revision-id]),
   :dependency-graph-id
   (reader-canonical-hash
    {:domain :uniform/sh06-dependency-graph-v1
     :nodes (:nodes graph)
     :edges (mapv #(dissoc % :source-span) (:edges graph))}),
   :slice (:slice artifact),
   :kind (:kind artifact),
   :resolution-chunks (:resolution-chunks chunks),
   :binding-id-chunks (:binding-id-chunks chunks),
   :domain :uniform/sh06-resolution-artifact-v1,
   :adapter-contract
   (get-in artifact [:uniform-resolution-boundary :adapter-contract]),
   :upstream-trace-id
   (get-in artifact [:sh05-macro-artifact :macro-expansion-trace-id]),
   :upstream-artifact-id
   (get-in artifact [:sh05-macro-artifact :artifact-id])}))

(defn
 artifact-identity-input
 [artifact operations]
 (let
  [sh06-resolution-artifact-identity-input-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-identity-input-with-chunks)
   sh06-resolution-product-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-identity-chunks)]
  (sh06-resolution-artifact-identity-input-with-chunks
   artifact
   (sh06-resolution-product-identity-chunks artifact))))

(defn
 artifact-id
 [artifact operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-artifact-identity-input
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-identity-input)]
  (reader-canonical-hash
   (sh06-resolution-artifact-identity-input artifact))))

(defn
 envelope-summary-with-chunks
 [artifact chunks]
 {:reference-count (count (:resolution-table artifact)),
  :binding-count (count (get-in artifact [:binding-table :bindings])),
  :artifact-id (:artifact-id artifact),
  :analysis-artifact-id
  (get-in
   artifact
   [:uniform-resolution-boundary :resolved-analysis :artifact-id]),
  :source-revision-id
  (get-in
   artifact
   [:uniform-resolution-boundary
    :authenticated-resolution-request
    :module
    :source-revision-id]),
  :slice :SH-06,
  :resolution-chunks (:resolution-chunks chunks),
  :binding-id-chunks (:binding-id-chunks chunks),
  :dependency-edge-count
  (count (get-in artifact [:dependency-graph :edges])),
  :upstream-artifact-id
  (get-in artifact [:sh05-macro-artifact :artifact-id])})

(defn
 envelope-summary
 [artifact operations]
 (let
  [sh06-resolution-envelope-summary-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-envelope-summary-with-chunks)
   sh06-resolution-product-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-identity-chunks)]
  (sh06-resolution-envelope-summary-with-chunks
   artifact
   (sh06-resolution-product-identity-chunks artifact))))


(defn
 envelope-descriptor
 [source-path binding summary operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   system-property
   (.valAt ^clojure.lang.ILookup operations :system-property)
   projection-name
   :resolution-product-identities
   fact-name
   :resolution-product-binding
   identity-name
   :resolution-result
   identity-domain
   :uniform/sh06-resolution-result-identity-v1
   evidence-id
   (p15-s23-c6c10-canonical-digest
    source-path
    {:domain :uniform/sh06-resolution-envelope-evidence-v1,
     :summary summary,
     :plan-semantic-hash (:plan-semantic-hash binding)})
   identity-preimage
   {:summary summary}
   observed-id
   (p15-s23-c6c10-canonical-digest
    source-path
    {:domain identity-domain, :semantic-input identity-preimage})
   fact-value
   {:family fact-name, :entries [summary]}
   sealed-artifact-id
   (p15-s23-c6c10-canonical-digest
    source-path
    {:resolution-result (:artifact-id summary)})]
  {:proof-composite
   {:proof-records [{:proof-id evidence-id, :status :checked}],
    :proof-certificate-table {evidence-id {:status :checked}},
    :proof-summary {:required 1, :checked 1},
    :proof-usage
    [{:proof-id evidence-id, :used-by :resolution-products}]},
   :effect-capability-relation
   {:effect-facts {:declared #{}, :observed #{}},
    :capability-facts {:required #{}, :granted #{}},
    :capability-proof-facts {:proof-ids [evidence-id]},
    :effect-order [],
    :provider-selections [],
    :grant-scopes []},
   :semantic-projections
   [{:name projection-name,
     :role :complete-resolution-product-identities,
     :entry-count (count summary),
     :value summary}],
   :stage (input :sh06-resolution-envelope-stage),
   :lineage
   [{:stage :sh06-resolution,
     :artifact-kind :uniform/sh06-resolution-artifact,
     :semantic-id (:artifact-id summary),
     :artifact-id sealed-artifact-id,
     :verification-id evidence-id,
     :relation :produced-from-uniform-resolution}],
   :identity-subjects
   [{:name identity-name,
     :domain identity-domain,
     :preimage identity-preimage,
     :observed-id observed-id}],
   :projection-contract
   {:contract-kind :uniform/sh06-resolution-product-envelope-contract,
    :contract-version 1,
    :profile :meta,
    :target :jvm,
    :required-semantic-projections [projection-name],
    :required-fact-families [fact-name],
    :required-identity-subjects [identity-name]},
   :schema-version 2,
   :source-revision
   {:source-content-hash (:source-content-hash binding),
    :builder-function 'sh06-build-resolution-template,
    :builder-semantic-hash
    (get
     (:public-function-hashes binding)
     'sh06-build-resolution-template),
    :source-byte-count (:source-byte-count binding),
    :functions-semantic-hash (:functions-semantic-hash binding),
    :source-language :uniform,
    :function-shapes (:public-function-shapes binding),
    :owner :sh06-resolution,
    :logical-source-path (input :sh06-resolution-source-relative-path),
    :plan-semantic-hash (:plan-semantic-hash binding)},
   :actual-path-provenance
   {:source-path source-path,
    :workspace-root (system-property "user.dir"),
    :invocation-root (system-property "user.dir")},
   :preservation
   {:requires [fact-name],
    :preserves [fact-name],
    :invalidates [],
    :regenerates [],
    :residual-checks
    [:identity-subject-equality :digest-graph-reachability]},
   :fact-transitions
   [{:name fact-name,
     :disposition :preserved,
     :input fact-value,
     :output fact-value,
     :input-count (count fact-value),
     :output-count (count fact-value),
     :evidence-ids [evidence-id]}],
   :reference-closure
   {:root-id "sh06-resolution-result",
    :node-ids ["sh06-resolution-result"],
    :proof-reference-ids [evidence-id],
    :observed-maximum-depth 0,
    :observed-node-count 1,
    :observed-edge-count 0,
    :runtime-check-reference-ids [],
    :fact-reference-ids [evidence-id],
    :edges [],
    :origin-reference-ids []},
   :artifact :uniform/private-authenticated-envelope-descriptor,
   :artifact-kind (input :sh06-resolution-sealed-artifact-kind)}))

(defn
 boundary-keys-for
 [boundary operations]
 (let
  [input (.valAt ^clojure.lang.ILookup operations :input)]
  (if
   (=
    :uniform/sh06-ordinary-module-resolution-request
    (get-in boundary [:authenticated-resolution-request :artifact]))
   (conj (input :sh06-resolution-boundary-keys) :module-inputs)
   (input :sh06-resolution-boundary-keys))))


(defn
 base-request
 [source-path sh05-artifact overrides operations]
 (let
  [parse-module
   (.valAt ^clojure.lang.ILookup operations :parse-module)
   sh06-resolution-analysis-inputs
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-analysis-inputs)
   sh06-resolution-core-records
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-core-records)
   sh06-resolution-definition-records
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-definition-records)
   sh06-resolution-dependency-edges
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-dependency-edges)
   sh06-resolution-envelope-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-envelope-id)
   sh06-resolution-explicit-candidate-records
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-explicit-candidate-records)
   sh06-resolution-import-binding-records
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-import-binding-records)
   sh06-resolution-import-records
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-import-records)
   sh06-resolution-package
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-package)
   sh06-resolution-source-revision-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-source-revision-id)
   forms
   (mapv :form (:expanded-syntax-stream sh05-artifact))
   module
   (parse-module source-path forms)
   imports
   (sh06-resolution-import-records source-path module overrides)
   explicit-definitions
   (sh06-resolution-explicit-candidate-records
    module
    sh05-artifact
    overrides)
   analysis-inputs
   (sh06-resolution-analysis-inputs module sh05-artifact overrides)
   source-revision-id
   (sh06-resolution-source-revision-id sh05-artifact)]
  {:definitions
   (vec
    (concat
     (sh06-resolution-definition-records module sh05-artifact)
     explicit-definitions)),
   :schema-version 1,
   :import-bindings
   (sh06-resolution-import-binding-records module imports overrides),
   :lexical-scopes (:lexical-scopes analysis-inputs),
   :references (:references analysis-inputs),
   :imports imports,
   :module
   {:capabilities (vec (sort (:capabilities module))),
    :c4-artifact-id (:artifact-id sh05-artifact),
    :package (sh06-resolution-package (:module module)),
    :exports (vec (:exports module)),
    :source-revision-id source-revision-id,
    :effects (vec (sort (:effects module))),
    :safety (:safety module),
    :target (:target module),
    :namespace (:module module),
    :profile (:profile module)},
   :macro-expansion-binding
   {:artifact :uniform/sh05-macro-expansion-binding,
    :schema-version 1,
    :c4-artifact-id (:artifact-id sh05-artifact),
    :source-revision-id source-revision-id,
    :macro-result-id (:expanded-syntax-stream-id sh05-artifact),
    :authenticated-envelope-id
    (sh06-resolution-envelope-id sh05-artifact)},
   :dependency-edges
   (sh06-resolution-dependency-edges
    source-path
    module
    imports
    overrides),
   :provenance {:actual-source-path source-path},
   :artifact :uniform/sh06-authenticated-c4-resolution-request,
   :core-bindings (sh06-resolution-core-records)}))

(defn
 module-request
 [sh05-artifact base views]
 (let
  [header
   (first (:expanded-syntax-stream sh05-artifact))
   imports
   (mapv
    (fn*
     [p1__253#]
     (->
      p1__253#
      (assoc :source-span (:span header))
      (assoc-in
       [:semantic-span :namespace-syntax-id]
       (:syntax/id header))))
    (:imports base))]
  (assoc
   base
   :artifact
   :uniform/sh06-ordinary-module-resolution-request
   :schema-version
   2
   :namespace-source
   {:semantic-span {:namespace-syntax-id (:syntax/id header)},
    :source-span (:span header)}
   :module-premises
   views
   :imports
   imports)))

(defn
 diagnostic-origin
 "Recover only the existing origin of an exact failed reference.\n  The caller has already authenticated the SH05 parent and request."
 [source-path sh05-artifact request diagnostic operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-source-revision-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-source-revision-id)
   references
   (:references request)
   syntax-stream
   (:expanded-syntax-stream sh05-artifact)
   facts
   (:facts diagnostic)
   details
   (:rule-specific facts)
   ordinal
   (get-in facts [:semantic-span :ordinal])
   reference-fields
   [:name :qualifier :position :scope-chain]]
  (when
   (and
    (= :c5-name-resolution (:diagnostic-family diagnostic))
    (= :name-resolution (:stage diagnostic))
    (not (contains? diagnostic :origin-chain))
    (map? facts)
    (map? details)
    (vector? references)
    (vector? syntax-stream)
    (integer? ordinal)
    (pos? ordinal)
    (<= ordinal (count references)))
   (let
    [reference
     (get references (dec ordinal))
     candidates
     (:candidate-bindings diagnostic)
     candidate-count
     (:candidate-count details)
     source-span
     (:source-span reference)
     selected?
     (= :r2 (get-in sh05-artifact [:uniform-macro-boundary :authenticated-sh04-artifact
                                   :c2-reader-artifact :reader-selection :reader-revision]))
     module
     (:module request)
     parent-binding
     (:macro-expansion-binding request)]
    (when
     (and
      (map? reference)
      (map? source-span)
      (every?
       (fn* [p1__254#] (contains? details p1__254#))
       reference-fields)
      (=
       (select-keys reference reference-fields)
       (select-keys details reference-fields))
      (integer? candidate-count)
      (not (neg? candidate-count))
      (vector? candidates)
      (<= (count candidates) candidate-count)
      (case
       (:id diagnostic)
       "C5-UNRESOLVED"
       (case
        (:reason details)
        :no-legal-binding
        (= 0 candidate-count (count candidates))
        :malformed-core-binding-availability
        (= 1 candidate-count (count candidates))
        false)
       "C5-ALIAS"
       (= 0 candidate-count (count candidates))
       "C5-AMBIGUOUS"
       (<= 2 (count candidates) candidate-count)
       ("C5-PRIVATE" "C5-CROSS-PROFILE" "C5-CAPABILITY" "C5-TARGET")
       (= 1 candidate-count (count candidates))
       false)
      (= (:reason facts) (:reason details))
      (= (:syntax-id diagnostic) (:syntax-id reference))
      (= (:symbol diagnostic) (:symbol reference))
      (= (:semantic-span facts) (:semantic-span reference))
      (=
       (:source-span diagnostic)
       (assoc source-span :source source-path))
      (=
       source-path
       (get-in request [:provenance :actual-source-path]))
      (= (:namespace diagnostic) (:namespace module))
      (= (:active-profile diagnostic) (:profile module))
      (= (:target diagnostic) (:target module))
      (=
       (:artifact-id sh05-artifact)
       (:c4-artifact-id module)
       (:c4-artifact-id parent-binding)
       (:c4-artifact-id facts))
      (=
       (:source-revision-id module)
       (:source-revision-id parent-binding)
       (:source-revision-id facts)
       (sh06-resolution-source-revision-id sh05-artifact))
      (=
       (:expanded-syntax-stream-id sh05-artifact)
       (:macro-result-id parent-binding))
      ;; On an R2 failure, replay the occurrence walk once. Two references
      ;; may have the same name, owner and origin but different positions.
      ;; The shadow policy affects the scopes, not reference coordinates.
      (or (not selected?)
          (let [analyze (:sh06-resolution-analysis-inputs operations)]
            (= reference (get (:references (analyze module sh05-artifact {})) (dec ordinal))))))
     (let
      [owners
       (filterv
        (fn
         [syntax]
         (and
          (= (:span syntax)
             (if selected?
               (or (get-in source-span [:reader-occurrence :owner-span]) source-span)
               source-span))
          (=
           (:syntax-id reference)
           (reader-canonical-hash
            {:domain :uniform/sh06-reference-syntax-v1,
             :owner-syntax-id (:syntax/id syntax),
             :ordinal ordinal,
             :symbol (:symbol reference),
             :position (:position reference)}))))
        syntax-stream)]
      (when
       (= 1 (count owners))
       (let
        [origin (:origin (first owners))]
        (when
         (and
          (vector? origin)
          (some
           (fn* [p1__255#] (= :generated (:kind p1__255#)))
           origin))
         origin)))))))))

(defn
 assemble-candidate
 "Build unpublished candidate products before envelope/proof admission."
 [source-path
  sh05-artifact
  contextual?
  module-inputs
  request
  binding
  run
  operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-artifact-identity-input-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-identity-input-with-chunks)
   sh06-resolution-envelope-summary-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-envelope-summary-with-chunks)
   sh06-resolution-product-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-identity-chunks)
   sh06-resolution-product-projections
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-projections)
   sh06-resolution-sh02-descriptor
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-sh02-descriptor)
   analysis
   (:resolved-analysis run)
   projections
   (sh06-resolution-product-projections analysis)
   plan-binding
   (dissoc binding :plan :source-text :input-key :reader-invocation)
   boundary-base
   (cond->
    {:plan-binding plan-binding,
     :template-verification (:template-verification run),
     :raw-template-result (:raw-template-result run),
     :clojure-adapter-residual? true,
     :authenticated-resolution-request request,
     :digest-requests (:digest-requests run),
     :resolved-digests (:resolved-digests run),
     :self-hosted? false,
     :resolved-analysis analysis,
     :slice :SH-06,
     :raw-analysis (:raw-analysis run),
     :resolved-verification (:resolved-verification run),
     :adapter-contract (input :sh06-resolution-adapter-contract),
     :target-source-reread? false,
     :owner :uniform-source}
    (not contextual?)
    (assoc :module-inputs module-inputs))
   artifact-base
   (merge
    {:sh05-macro-artifact sh05-artifact,
     :capability-based-proof nil,
     :diagnostics [],
     :task "SH-06",
     :artifact-id nil,
     :document-set ["L3" "C5"],
     :governing-document (input :c5-resolution-governing-document),
     :execution-boundary
     {:resolution-authority :uniform,
      :uniform-module 'uniform.resolution,
      :plan-runner :clojure-stage0,
      :digest-resolver :clojure-stage0,
      :envelope-binder :clojure-stage0,
      :compatibility-adapter :clojure-stage0,
      :self-hosted? false},
     :status :accepted,
     :slice :SH-06,
     :kind :uniform/sh06-resolution-artifact,
     :provenance
     {:source-path source-path,
      :source-revision-id
      (get-in request [:module :source-revision-id])},
     :uniform-resolution-boundary boundary-base,
     :pass
     {:name :sh06-uniform-name-resolution,
      :input :authenticated-sh05-expanded-syntax,
      :output :authenticated-sh06-namespace-analysis,
      :preserves
      [:source-spans
       :syntax-ids
       :macro-lineage
       :profile
       :target
       :effects
       :capabilities],
      :rejects (input :c5-resolution-diagnostic-ids)}}
    projections)
   identity-chunks
   (sh06-resolution-product-identity-chunks artifact-base)
   artifact-id
   (reader-canonical-hash
    (sh06-resolution-artifact-identity-input-with-chunks
     artifact-base
     identity-chunks))
   artifact-with-id
   (assoc artifact-base :artifact-id artifact-id)
   summary
   (sh06-resolution-envelope-summary-with-chunks
    artifact-with-id
    identity-chunks)
   descriptor
   (sh06-resolution-sh02-descriptor source-path binding summary)]
  {:artifact artifact-with-id, :descriptor descriptor}))


(defn
 verify-current*
 [artifact construction? context operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   p15-s23-stage2-sh02-descriptor-envelope-verify!
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-sh02-descriptor-envelope-verify!)
   reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-artifact-identity-input-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-identity-input-with-chunks)
   sh06-resolution-boundary-keys-for
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-keys-for)
   sh06-resolution-context-plan-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-context-plan-binding!)
   sh06-resolution-current-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-current-binding!)
   sh06-resolution-envelope-source-options
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-envelope-source-options)
   sh06-resolution-envelope-summary-with-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-envelope-summary-with-chunks)
   sh06-resolution-module-request
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-module-request)
   sh06-resolution-product-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-identity-chunks)
   sh06-resolution-product-projections
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-product-projections)
   sh06-resolution-request
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-request)
   sh06-resolution-run-request!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-run-request!)
   sh06-resolution-sh02-descriptor
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-sh02-descriptor)
   sh06-resolution-verify-sh05
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-verify-sh05)
   legacy?
   (= :uniform.bootstrap/legacy context)
   source-path
   (or
    (get-in artifact [:provenance :source-path])
    "<sh06-resolution-artifact>")
   boundary
   (:uniform-resolution-boundary artifact)
   analysis
   (:resolved-analysis boundary)
   sh05-artifact
   (:sh05-macro-artifact artifact)
   sh05-report
   (try
    (sh06-resolution-verify-sh05 sh05-artifact)
    (catch Throwable _ {:status :failed}))
   binding
   (try
    (if
     legacy?
     (sh06-resolution-current-binding! source-path)
     (sh06-resolution-context-plan-binding! source-path context))
    (catch Throwable _ nil))
   expected-plan-binding
   (when
    binding
    (dissoc binding :plan :source-text :input-key :reader-invocation))
   replay
   (when
    (and binding (= :passed (:status sh05-report)))
    (try
     (let
      [request
       (if
        legacy?
        (binding [*verified-sh05-parent* sh05-artifact]
          (sh06-resolution-module-request
           source-path
           sh05-artifact
           (:module-inputs boundary)))
        (sh06-resolution-request source-path sh05-artifact context))
       run
       (sh06-resolution-run-request! source-path binding request)]
      {:status :passed, :request request, :run run})
     (catch
      InterruptedException
      interrupted
      (.interrupt (Thread/currentThread))
      (throw interrupted))
     (catch
      Throwable
      error
      {:status :failed,
       :contained-host-error (.getName (class error)),
       :contained-diagnostic
       (when
        (instance? clojure.lang.ExceptionInfo error)
        (:id (ex-data error)))})))
   expected-request
   (:request replay)
   expected-run
   (:run replay)
   uniform-report
   (or (:resolved-verification expected-run) {:status :failed})
   projections
   (when
    (map? analysis)
    (sh06-resolution-product-projections analysis))
   identity-chunks
   (sh06-resolution-product-identity-chunks artifact)
   summary
   (sh06-resolution-envelope-summary-with-chunks
    artifact
    identity-chunks)
   expected-descriptor
   (when
    binding
    (sh06-resolution-sh02-descriptor source-path binding summary))
   envelope-ok?
   (and
    expected-descriptor
    (=
     expected-descriptor
     (:authenticated-envelope-descriptor boundary))
    (try
     (p15-s23-stage2-sh02-descriptor-envelope-verify!
      (:authenticated-envelope boundary)
      (input :sh06-resolution-envelope-stage)
      (input :sh06-resolution-sealed-artifact-kind)
      expected-descriptor
      source-path
      (sh06-resolution-envelope-source-options binding))
     true
     (catch Throwable _ false)))
   base-checks
   (cond->
    {:pass-contract-current?
     (= (input :sh06-resolution-pass-contract) (:pass artifact)),
     :governing-document-current?
     (=
      (input :c5-resolution-governing-document)
      (:governing-document artifact)),
     :exact-boundary-shape?
     (=
      (sh06-resolution-boundary-keys-for boundary)
      (set (keys boundary))),
     :digest-requests-current?
     (and
      expected-run
      (= (:digest-requests expected-run) (:digest-requests boundary))),
     :raw-analysis-current?
     (and
      expected-run
      (= (:raw-analysis expected-run) (:raw-analysis boundary))),
     :exact-artifact-shape?
     (= (input :sh06-resolution-artifact-keys) (set (keys artifact))),
     :exact-kind?
     (= :uniform/sh06-resolution-artifact (:kind artifact)),
     :raw-template-result-current?
     (and
      expected-run
      (=
       (:raw-template-result expected-run)
       (:raw-template-result boundary))),
     :document-set-current? (= ["L3" "C5"] (:document-set artifact)),
     :invalidation-current?
     (=
      (:incremental-invalidation-keys projections)
      (:incremental-invalidation-keys artifact)),
     :namespace-analysis-current?
     (=
      (:namespace-analysis projections)
      (:namespace-analysis artifact)),
     :template-verification-current?
     (and
      expected-run
      (=
       (:template-verification expected-run)
       (:template-verification boundary))),
     :resolution-table-current?
     (= (:resolution-table projections) (:resolution-table artifact)),
     :execution-boundary-current?
     (=
      (input :sh06-resolution-execution-boundary-contract)
      (:execution-boundary artifact)),
     :resolved-verification-current?
     (and
      expected-run
      (=
       (:resolved-verification expected-run)
       (:resolved-verification boundary))),
     :artifact-identity-current?
     (=
      (:artifact-id artifact)
      (reader-canonical-hash
       (sh06-resolution-artifact-identity-input-with-chunks
        artifact
        identity-chunks))),
     :fixed-boundary-contract?
     (=
      {:slice :SH-06,
       :owner :uniform-source,
       :adapter-contract (input :sh06-resolution-adapter-contract),
       :target-source-reread? false,
       :clojure-adapter-residual? true,
       :self-hosted? false}
      (select-keys
       boundary
       [:slice
        :owner
        :adapter-contract
        :target-source-reread?
        :clojure-adapter-residual?
        :self-hosted?])),
     :import-export-current?
     (=
      (:import-export-table projections)
      (:import-export-table artifact)),
     :cross-profile-current?
     (=
      (:cross-profile-edge-report projections)
      (:cross-profile-edge-report artifact)),
     :fresh-upstream-sh05-verification?
     (= :passed (:status sh05-report)),
     :trusted-artifact-carrier? true,
     :lexical-scope-current?
     (=
      (:lexical-scope-graph projections)
      (:lexical-scope-graph artifact)),
     :accepted-diagnostics-empty? (empty? (:diagnostics artifact)),
     :provenance-current?
     (let
      [source-revision-id
       (get-in
        boundary
        [:authenticated-resolution-request
         :module
         :source-revision-id])]
      (and
       (=
        {:source-path source-path,
         :source-revision-id source-revision-id}
        (:provenance artifact))
       (=
        source-path
        (get-in
         boundary
         [:authenticated-resolution-request
          :provenance
          :actual-source-path])))),
     :resolved-digests-current?
     (and
      expected-run
      (=
       (:resolved-digests expected-run)
       (:resolved-digests boundary))),
     :alias-table-current?
     (= (:alias-table projections) (:alias-table artifact)),
     :resolved-analysis-current?
     (and
      expected-run
      (=
       (:resolved-analysis expected-run)
       (:resolved-analysis boundary))),
     :binding-table-current?
     (= (:binding-table projections) (:binding-table artifact)),
     :fresh-uniform-request-replay? (= :passed (:status replay)),
     :fresh-sh02-envelope-verified? envelope-ok?,
     :plan-binding-current?
     (and
      expected-plan-binding
      (= expected-plan-binding (:plan-binding boundary))),
     :accepted-status? (= :accepted (:status artifact)),
     :fresh-uniform-verification? (= :passed (:status uniform-report)),
     :dependency-graph-current?
     (= (:dependency-graph projections) (:dependency-graph artifact)),
     :upstream-request-binding?
     (and
      (=
       (:artifact-id sh05-artifact)
       (get-in
        boundary
        [:authenticated-resolution-request :module :c4-artifact-id]))
      (=
       (:expanded-syntax-stream-id sh05-artifact)
       (get-in
        boundary
        [:authenticated-resolution-request
         :macro-expansion-binding
         :macro-result-id]))),
     :trusted-semantic-components? true,
     :authenticated-resolution-request-current?
     (and
      expected-request
      (=
       expected-request
       (:authenticated-resolution-request boundary)))}
    (not legacy?)
    (assoc
     :resolution-plan-authority-current?
     (boolean binding)
     :external-binding-authority-current?
     (boolean
      (and
       expected-request
       (=
        (:authority-id (:external-binding-authority context))
        (reader-canonical-hash
         [:uniform/sh07-b51-c5-external-binding-authority-v1
          (dissoc
           (:external-binding-authority context)
           :authority-id)]))))))
   base-failed
   (->>
    base-checks
    (keep (fn [[key passed?]] (when-not passed? key)))
    vec)
   expected-embedded-proof
   (assoc
    base-checks
    :embedded-capability-proof-current?
    true
    :artifact
    :uniform/sh06-resolution-capability-proof
    :status
    (if (empty? base-failed) :complete :failed)
    :failed-checks
    base-failed)
   embedded-proof-current?
   (or
    (and construction? (nil? (:capability-based-proof artifact)))
    (= expected-embedded-proof (:capability-based-proof artifact)))
   checks
   (assoc
    base-checks
    :embedded-capability-proof-current?
    embedded-proof-current?)
   failed
   (->> checks (keep (fn [[key passed?]] (when-not passed? key))) vec)]
  {:artifact :uniform/sh06-resolution-artifact-verification,
   :status (if (empty? failed) :passed :failed),
   :checks checks,
   :failed-checks failed,
   :source-path source-path,
   :uniform-verification uniform-report,
   :upstream-verification sh05-report}))

(defn
 verify*
 [artifact construction? context operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   sh06-resolution-artifact-verification-bounded*
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-verification-bounded*)
   sh06-resolution-boundary-keys-for
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-keys-for)
   sh06-resolution-carrier-validation
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-carrier-validation)
   sh06-resolution-component-validations
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-component-validations)
   legacy?
   (= :uniform.bootstrap/legacy context)
   shared-passed
   (java.util.IdentityHashMap.)
   aggregate-validation
   (sh06-resolution-carrier-validation artifact shared-passed)
   carrier-ok?
   (= :passed (:status aggregate-validation))
   boundary
   (when
    (and carrier-ok? (map? artifact))
    (:uniform-resolution-boundary artifact))
   shape-checks
   {:trusted-artifact-carrier? carrier-ok?,
    :top-level-artifact-map? (and carrier-ok? (map? artifact)),
    :exact-artifact-shape?
    (and
     carrier-ok?
     (map? artifact)
     (= (input :sh06-resolution-artifact-keys) (set (keys artifact)))),
    :resolution-boundary-map? (map? boundary),
    :exact-boundary-shape?
    (and
     (map? boundary)
     (=
      (sh06-resolution-boundary-keys-for boundary)
      (set (keys boundary))))}
   shape-failed
   (->>
    shape-checks
    (keep (fn [[key passed?]] (when-not passed? key)))
    vec)
   component-validations
   (when
    (empty? shape-failed)
    (sh06-resolution-component-validations artifact shared-passed))
   components-ok?
   (and
    component-validations
    (every?
     (fn* [p1__158#] (= :passed (:status p1__158#)))
     (vals component-validations)))
   preflight-checks
   (assoc
    shape-checks
    :trusted-semantic-components?
    (boolean components-ok?))
   preflight-failed
   (->>
    preflight-checks
    (keep (fn [[key passed?]] (when-not passed? key)))
    vec)]
  (if
   (empty? preflight-failed)
   (if
    legacy?
    (sh06-resolution-artifact-verification-bounded*
     artifact
     construction?)
    (sh06-resolution-artifact-verification-bounded*
     artifact
     construction?
     context))
   {:upstream-verification nil,
    :failed-checks preflight-failed,
    :checks preflight-checks,
    :source-path "<sh06-resolution-artifact>",
    :uniform-verification nil,
    :component-validations component-validations,
    :status :failed,
    :artifact :uniform/sh06-resolution-artifact-verification,
    :carrier-validation aggregate-validation})))

(defn
 verification-failure
 [error]
 {:artifact :uniform/sh06-resolution-artifact-verification,
  :status :failed,
  :checks {:contained-host-resource-failure? false},
  :failed-checks [:contained-host-resource-failure?],
  :source-path "<sh06-resolution-artifact>",
  :contained-host-error (.getName (class error)),
  :uniform-verification nil,
  :upstream-verification nil})

(defn
 verify-contained*
 [artifact construction? context operations]
 (let
  [sh06-resolution-artifact-verification*
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-artifact-verification*)
   sh06-resolution-contained-verification-failure
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-contained-verification-failure)]
  (try
   (if
    (= :uniform.bootstrap/legacy context)
    (sh06-resolution-artifact-verification* artifact construction?)
    (sh06-resolution-artifact-verification*
     artifact
     construction?
     context))
   (catch
    InterruptedException
    interrupted
    (.interrupt (Thread/currentThread))
    (throw interrupted))
   (catch
    StackOverflowError
    error
    (sh06-resolution-contained-verification-failure error))
   (catch
    OutOfMemoryError
    error
    (sh06-resolution-contained-verification-failure error))
   (catch
    AssertionError
    error
    (sh06-resolution-contained-verification-failure error))
   (catch
    LinkageError
    error
    (sh06-resolution-contained-verification-failure error))
   (catch
    Exception
    error
    (sh06-resolution-contained-verification-failure error)))))

(defn
 verify
 "Check a published artifact using explicit owner operations; no publication authority."
 [artifact context operations]
 (verify-contained* artifact false context operations))


(defn
 require-carrier!
 [source-path carrier value operations]
 (let
  [p15-s23-trusted-carrier-validation
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-trusted-carrier-validation)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   validation
   (p15-s23-trusted-carrier-validation value :default-only :hosted-initializer)]
  (when-not
   (= :passed (:status validation))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    source-path
    :untrusted-sh06-resolution-carrier
    (select-keys validation [:reason :class])
    {:carrier carrier}))
  validation))

(defn
 digest-reference
 [value]
 (when
  (and
   (map? value)
   (= #{:digest-ref} (set (keys value)))
   (integer? (:digest-ref value))
   (not (neg? (:digest-ref value))))
  (:digest-ref value)))

(defn
 resolve-declared-id!
 [source-path value resolved-digests slot operations]
 (let
  [p15-s23-sh02-sha256-id?
   (.valAt ^clojure.lang.ILookup operations :p15-s23-sh02-sha256-id?)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-digest-reference
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-digest-reference)
   ordinal
   (sh06-resolution-digest-reference value)
   resolved
   (when (some? ordinal) (get resolved-digests ordinal))]
  (when-not
   (and (some? ordinal) (p15-s23-sh02-sha256-id? resolved))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    source-path
    slot
    value
    {:resolved-digest resolved, :digest-ordinal ordinal}))
  resolved))

(defn
 resolve-record-binding-id!
 [source-path record resolved-digests slot operations]
 (let
  [sh06-resolution-resolve-declared-id!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-declared-id!)]
  (assoc
   record
   :binding-id
   (sh06-resolution-resolve-declared-id!
    source-path
    (:binding-id record)
    resolved-digests
    slot))))

(defn
 resolve-analysis!
 ([source-path raw-analysis resolved-digests operations]
  (let
   [sh06-resolution-resolve-analysis!
    (.valAt
     ^clojure.lang.ILookup operations
     :sh06-resolution-resolve-analysis!)]
   (sh06-resolution-resolve-analysis!
    source-path
    raw-analysis
    resolved-digests
    false)))
 ([source-path
   raw-analysis
   resolved-digests
   allow-pending-artifact-id?
   operations]
  (let
   [sh06-resolution-digest-reference
    (.valAt
     ^clojure.lang.ILookup operations
     :sh06-resolution-digest-reference)
    sh06-resolution-resolve-declared-id!
    (.valAt
     ^clojure.lang.ILookup operations
     :sh06-resolution-resolve-declared-id!)
    sh06-resolution-resolve-record-binding-id!
    (.valAt
     ^clojure.lang.ILookup operations
     :sh06-resolution-resolve-record-binding-id!)
    bindings
    (mapv
     (fn*
      [p1__152#]
      (sh06-resolution-resolve-record-binding-id!
       source-path
       p1__152#
       resolved-digests
       :binding-table-binding-id))
     (:binding-table raw-analysis))
    resolutions
    (mapv
     (fn*
      [p1__153#]
      (sh06-resolution-resolve-record-binding-id!
       source-path
       p1__153#
       resolved-digests
       :resolution-table-binding-id))
     (:resolution-table raw-analysis))
    binding-identities
    (mapv
     (fn*
      [p1__154#]
      (sh06-resolution-resolve-declared-id!
       source-path
       p1__154#
       resolved-digests
       :identity-preimage-binding-identity))
     (get-in raw-analysis [:identity-preimage :binding-identities]))
    invalidation-binding-ids
    (mapv
     (fn*
      [p1__155#]
      (sh06-resolution-resolve-declared-id!
       source-path
       p1__155#
       resolved-digests
       :incremental-invalidation-binding-id))
     (get-in
      raw-analysis
      [:incremental-invalidation-inputs :binding-ids]))
    identity-preimage
    (->
     (:identity-preimage raw-analysis)
     (assoc :binding-identities binding-identities)
     (assoc
      :resolutions
      (mapv
       (fn* [p1__156#] (dissoc p1__156# :source-span))
       resolutions)))
    artifact-ordinal
    (sh06-resolution-digest-reference (:artifact-id raw-analysis))
    artifact-id
    (if
     (and
      allow-pending-artifact-id?
      (= artifact-ordinal (count resolved-digests)))
     (:artifact-id raw-analysis)
     (sh06-resolution-resolve-declared-id!
      source-path
      (:artifact-id raw-analysis)
      resolved-digests
      :namespace-analysis-artifact-id))]
   (->
    raw-analysis
    (assoc :artifact-id artifact-id)
    (assoc :binding-table bindings)
    (assoc :resolution-table resolutions)
    (assoc :identity-preimage identity-preimage)
    (assoc-in
     [:incremental-invalidation-inputs :binding-ids]
     invalidation-binding-ids)))))

(defn
 resolve-digest-requests!
 [source-path raw-analysis digest-requests operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-resolve-analysis!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-analysis!)]
  (when-not
   (and (vector? digest-requests) (seq digest-requests))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    source-path
    :resolution-digest-requests
    digest-requests
    {}))
  (let
   [binding-count (count (:binding-table raw-analysis))]
   (when-not
    (= (inc binding-count) (count digest-requests))
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :complete-resolution-digest-requests
     digest-requests
     {:binding-count binding-count}))
   (loop
    [remaining digest-requests resolved []]
    (if
     (empty? remaining)
     resolved
     (let
      [request
       (first remaining)
       ordinal
       (:ordinal request)
       purpose
       (:purpose request)
       preimage
       (if
        (= purpose :sh06-namespace-analysis-id)
        (:identity-preimage
         (sh06-resolution-resolve-analysis!
          source-path
          raw-analysis
          resolved
          true))
        (:preimage request))]
      (when-not
       (= ordinal (count resolved))
       (sh06-resolution-boundary-fail!
        "C5-UNRESOLVED"
        source-path
        :ordered-resolution-digest-requests
        request
        {:resolved-count (count resolved)}))
      (recur
       (rest remaining)
       (conj
        resolved
        (reader-canonical-hash
         {:domain :uniform/sh06-declared-digest-v1,
          :purpose purpose,
          :preimage preimage})))))))))

(defn
 raise-rejection!
 [source-path template operations]
 (let
  [input
   (.valAt ^clojure.lang.ILookup operations :input)
   c5-resolution-fail!
   (.valAt ^clojure.lang.ILookup operations :c5-resolution-fail!)
   p15-s23-sh02-sha256-id?
   (.valAt ^clojure.lang.ILookup operations :p15-s23-sh02-sha256-id?)
   reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)
   diagnostic
   (first (:diagnostics template))
   requests
   (:digest-requests template)
   request
   (first requests)
   diagnostic-id
   (reader-canonical-hash
    {:domain :uniform/sh06-declared-digest-v1,
     :purpose (:purpose request),
     :preimage (:preimage request)})
   rule
   (:rule diagnostic)]
  (when-not
   (and
    (= :rejected (:status template))
    (= 1 (count (:diagnostics template)))
    (= 1 (count requests))
    (contains? (set (input :c5-resolution-diagnostic-ids)) rule)
    (= 0 (:ordinal request))
    (= :sh06-resolution-diagnostic-id (:purpose request))
    (= {:digest-ref 0} (:diagnostic-id-request diagnostic))
    (p15-s23-sh02-sha256-id? diagnostic-id))
   (sh06-resolution-boundary-fail!
    "C5-UNRESOLVED"
    source-path
    :exact-uniform-resolution-rejection
    template
    {}))
  (c5-resolution-fail!
   rule
   source-path
   (assoc
    diagnostic
    :source-span
    (assoc
     (or (:source-span diagnostic) (source-span source-path 0))
     :source
     source-path))
   {:severity :error,
    :profile (:profile diagnostic),
    :diagnostic-id diagnostic-id,
    :facts (:facts diagnostic),
    :remediation (:remediation diagnostic)})))

(defn
 run-request!
 [source-path binding request operations]
 (let
  [sh06-resolution-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-boundary-fail!)
   sh06-resolution-execute!
   (.valAt ^clojure.lang.ILookup operations :sh06-resolution-execute!)
   sh06-resolution-raise-rejection!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-raise-rejection!)
   sh06-resolution-require-carrier!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-require-carrier!)
   sh06-resolution-resolve-analysis!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-analysis!)
   sh06-resolution-resolve-digest-requests!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh06-resolution-resolve-digest-requests!)]
  (sh06-resolution-require-carrier!
   source-path
   :authenticated-sh06-resolution-request
   request)
  (let
   [template
    (sh06-resolution-execute!
     source-path
     binding
     'sh06-build-resolution-template
     [request])]
   (sh06-resolution-require-carrier!
    source-path
    :uniform-resolution-template
    template)
   (case
    (:status template)
    :rejected
    (sh06-resolution-raise-rejection! source-path template)
    :accepted
    (let
     [raw-analysis
      (:namespace-analysis-template template)
      digest-requests
      (:digest-requests template)
      template-verification
      (sh06-resolution-execute!
       source-path
       binding
       'sh06-verify-resolution-template
       [raw-analysis digest-requests])
      _
      (when-not
       (= :passed (:status template-verification))
       (sh06-resolution-boundary-fail!
        "C5-UNRESOLVED"
        source-path
        :fresh-uniform-resolution-template-verification
        template-verification
        {}))
      resolved-digests
      (sh06-resolution-resolve-digest-requests!
       source-path
       raw-analysis
       digest-requests)
      resolved-analysis
      (sh06-resolution-resolve-analysis!
       source-path
       raw-analysis
       resolved-digests)
      resolved-verification
      (sh06-resolution-execute!
       source-path
       binding
       'sh06-verify-resolution-resolved
       [resolved-analysis digest-requests resolved-digests])]
     (sh06-resolution-require-carrier!
      source-path
      :resolved-uniform-resolution-analysis
      resolved-analysis)
     (when-not
      (= :passed (:status resolved-verification))
      (sh06-resolution-boundary-fail!
       "C5-UNRESOLVED"
       source-path
       :fresh-uniform-resolution-resolved-verification
       resolved-verification
       {}))
     {:raw-template-result template,
      :raw-analysis raw-analysis,
      :resolved-analysis resolved-analysis,
      :digest-requests digest-requests,
      :resolved-digests resolved-digests,
      :template-verification template-verification,
      :resolved-verification resolved-verification})
    (sh06-resolution-boundary-fail!
     "C5-UNRESOLVED"
     source-path
     :uniform-resolution-result-status
     template
     {})))))

(defn
 order-compatibility
 [order]
 (case
  order
  :local-lexical-binding
  :local
  :current-namespace-binding
  :namespace
  :alias-qualified-required-binding
  :alias-qualified
  :fully-qualified-namespace-binding
  :fully-qualified
  :profile-allowed-core-binding
  :core-auto-import
  :explicit-foreign-import-binding
  :foreign
  order))

(let [private-implementation (:private-implementation namespace-contract)
      private-names (if (map? private-implementation)
                      (keys private-implementation)
                      private-implementation)]
  (doseq
   [name (concat (keys (:public-api namespace-contract)) private-names)
    :let [operation (get (ns-interns *ns*) name)]]
   (alter-meta!
    operation
    assoc
    :uniform/namespace-contract
    namespace-contract)
   (when (some #{name} private-names)
     (alter-meta! operation assoc :private true))))
