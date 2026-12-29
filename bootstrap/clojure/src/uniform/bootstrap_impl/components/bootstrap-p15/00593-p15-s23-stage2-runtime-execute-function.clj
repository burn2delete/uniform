(declare p15-s23-stage2-module-entry-scope! p15-s23-stage2-module-scope? p15-s23-stage2-module-execute-function
         p15-s23-runtime-stage-operations)

(def ^:private p15-s23-stage2-plan-compiler-ops
  (delay
    (let [bootstrap-ns (the-ns 'uniform.bootstrap)
          resolve-bootstrap!
          (fn [sym]
            (or (ns-resolve bootstrap-ns sym)
                (throw (ex-info "Missing bootstrap hook var for Stage2 plan compiler"
                                {:symbol sym}))))
          hook-vars
          (into [#'uniform.runtime/execute-function-scoped
                 #'uniform.runtime/execute-function
                 #'uniform.runtime/execute-instructions-scoped
                 #'uniform.runtime/execute-instruction-scoped
                 #'uniform.runtime/execute-value-scoped
                 #'uniform.runtime/execute-values-scoped
                 #'uniform.runtime/execute-map-entries-scoped
                 #'uniform.runtime/execute-call-scoped
                 #'uniform.runtime/execute-generic-builtin-call-scoped
                 #'uniform.runtime/hosted-builtin
                 #'uniform.runtime/hosted-unary-builtin
                 #'uniform.runtime/hosted-add
                 #'uniform.runtime/hosted-subtract
                 #'uniform.runtime/hosted-multiply
                 #'uniform.runtime/hosted-divide
                 #'uniform.runtime/hosted-equal
                 #'uniform.runtime/hosted-less-than
                 #'uniform.runtime/hosted-greater-than
                 #'uniform.runtime/hosted-less-than-or-equal
                 #'uniform.runtime/hosted-greater-than-or-equal
                 #'uniform.runtime/hosted-str
                 #'uniform.runtime/hosted-get
                 #'uniform.runtime/fail-builtin-error!
                 #'uniform.runtime/fail-call-arity!
                 #'uniform.runtime/fail-recur!
                 #'uniform.runtime/nontail-value!
                 #'uniform.runtime/bind-values
                 #'declared-reader-bridge/native-scope!
                 #'declared-reader-bridge/registered-scope?
                 #'declared-reader-bridge/assert-function-entry!]
                (map resolve-bootstrap!)
                '[fail!
                  validate-module-effects!
                  p15-s23-stage2-runtime-execute-function-scoped
                  p15-s23-stage2-runtime-execute-instruction-scoped
                  p15-s23-stage2-runtime-execute-instruction
                  p15-s23-stage2-runtime-execute-instructions-scoped
                  p15-s23-stage2-runtime-execute-value-scoped
                  p15-s23-stage2-runtime-execute-values-scoped
                  p15-s23-stage2-runtime-execute-map-entries-scoped
                  p15-s23-stage2-runtime-execute-call-scoped
                  p15-s23-stage2-runtime-execute-generic-builtin-call-scoped
                  p15-s23-stage2-runtime-invoke-builtin
                  p15-s23-stage2-runtime-invoke-unary-or-generic-builtin
                  p15-s23-stage2-runtime-invoke-get
                  p15-s23-stage2-runtime-fail-call-arity!
                  p15-s23-stage2-runtime-fail-builtin-error!
                  p15-s23-stage2-runtime-nontail-value!
                  p15-s23-stage2-runtime-recur-fail!
                  p15-s23-stage2-runtime-source-throw!
                  p15-s23-sh07-runtime-invoke-compiler-internal-builtin
                  p15-s23-sh07-b51-runtime-authorize-external-link
                  p15-s23-sh07-b51-runtime-execute-external-machine
                  p15-s23-sh07-b51-assert-scoped-function-entry!
                  p15-s23-stage2-module-entry-scope!
                  p15-s23-stage2-module-scope?
                  p15-s23-stage2-module-authorize-call!
                  p15-s23-seed-readable-normalized-rest
                  p15-s23-seed-readable-pr-str
                  p15-s23-stage2-native-map-datum
                  p15-s23-stage2-native-map-ordinal
                  p15-s23-stage2-native-first-datum
                  p15-s23-stage2-native-first-map
                  p15-s23-stage2-native-value-kind
                  p15-s23-stage2-native-collection-count
                  p15-s23-stage2-native-nonempty?
                  p15-s23-stage2-native-rest-list
                  p15-s23-stage2-builtin-native-data-equal?
                  p15-s23-stage2-native-vector-nth
                  p15-s23-stage2-builtin-native-vector-ordinal
                  p15-s23-stage2-native-data-map-insert-missing
                  p15-s23-stage2-native-data-map-assoc
                  p15-s23-stage2-builtin-native-datum-list
                  p15-s23-stage2-native-traversal-items
                  p15-s23-stage2-native-list-prepend-vector
                  p15-s23-stage2-native-map-entry-list
                  p15-s23-stage2-native-list-to-set
                  p15-s23-stage2-builtin-native-entry-list-to-map
                  p15-s23-stage2-builtin-native-data-entry-list-to-map
                  p15-s23-stage2-scalar-id-member?
                  p15-s23-stage2-builtin-exact-integer-add
                  p15-s23-stage2-builtin-exact-integer-subtract
                  p15-s23-stage2-builtin-exact-integer-multiply
                  p15-s23-stage2-builtin-nonnegative-integer-quotient
                  p15-s23-stage2-builtin-nonnegative-integer?
                  p15-s23-stage2-builtin-positive-integer?
                  p15-s23-stage2-exact-keyword-keys?
                  p15-s23-stage2-singleton-ordinal-map?
                  p15-s23-stage2-sha256-id?
                  p15-s23-stage2-builtin-unqualified-symbol?
                  p15-s23-stage2-builtin-qualified-symbol-match-entry?
                  p15-s23-stage2-builtin-canonical-signed-integer-string?
                  p15-s23-stage2-native-carrier-header
                  p15-s23-stage2-bootstrap-native-identical?
                  p15-s23-stage2-assert-native-plan!])
          ^objects hook-var-array (object-array hook-vars)
          ^objects hook-root-array (object-array (map #(.getRawRoot ^clojure.lang.Var %) hook-vars))
          hook-count (alength hook-var-array)
          hooks-unmodified?
          (fn []
            (loop [i 0]
              (if (< i hook-count)
                (let [^clojure.lang.Var v (aget hook-var-array i)]
                  (if (and (identical? (.getRawRoot v) (aget hook-root-array i))
                           (nil? (.getThreadBinding v)))
                    (recur (inc i))
                    false))
                true)))
          ops (p15-s23-runtime-stage-operations)]
      {:hooks-unmodified? hooks-unmodified?
       :verified-native-plan-token p15-s23-stage2-verified-native-plan-token
       :interpreter-fn (fn [runtime plan callee args public-invocation-scope]
                         (uniform.runtime/execute-function-scoped
                          runtime plan callee args public-invocation-scope ops))
       :native-scope! @(:native-scope! ops)
       :module-entry-scope! @(:module-entry-scope! ops)
       :module-scope? @(:module-scope? ops)
       :execute-function-scoped @(:execute-function-scoped ops)
       :fail! @(:fail! ops)
       :fail-call-arity! @(:fail-call-arity! ops)
       :fail-builtin-error! @(resolve-bootstrap! 'p15-s23-stage2-runtime-fail-builtin-error!)
       :validate-module-effects! @(resolve-bootstrap! 'validate-module-effects!)
       :source-throw! @(resolve-bootstrap! 'p15-s23-stage2-runtime-source-throw!)
       :normalized-rest @(resolve-bootstrap! 'p15-s23-seed-readable-normalized-rest)
       :readable-pr-str @(resolve-bootstrap! 'p15-s23-seed-readable-pr-str)
       :invoke-builtin @(resolve-bootstrap! 'p15-s23-stage2-runtime-invoke-builtin)
       :invoke-compiler-internal-builtin @(resolve-bootstrap! 'p15-s23-sh07-runtime-invoke-compiler-internal-builtin)
       :authorize-external-link @(resolve-bootstrap! 'p15-s23-sh07-b51-runtime-authorize-external-link)
       :execute-external-machine @(resolve-bootstrap! 'p15-s23-sh07-b51-runtime-execute-external-machine)
       :module-authorize-call! @(resolve-bootstrap! 'p15-s23-stage2-module-authorize-call!)
       :native-map-datum @(resolve-bootstrap! 'p15-s23-stage2-native-map-datum)
       :native-map-ordinal @(resolve-bootstrap! 'p15-s23-stage2-native-map-ordinal)
       :native-first-datum @(resolve-bootstrap! 'p15-s23-stage2-native-first-datum)
       :native-first-map @(resolve-bootstrap! 'p15-s23-stage2-native-first-map)
       :native-value-kind @(resolve-bootstrap! 'p15-s23-stage2-native-value-kind)
       :native-collection-count @(resolve-bootstrap! 'p15-s23-stage2-native-collection-count)
       :native-nonempty? @(resolve-bootstrap! 'p15-s23-stage2-native-nonempty?)
       :native-rest-list @(resolve-bootstrap! 'p15-s23-stage2-native-rest-list)
       :native-data-equal? @(resolve-bootstrap! 'p15-s23-stage2-builtin-native-data-equal?)
       :native-vector-datum @(resolve-bootstrap! 'p15-s23-stage2-native-vector-nth)
       :native-vector-ordinal @(resolve-bootstrap! 'p15-s23-stage2-builtin-native-vector-ordinal)
       :native-data-map-insert-missing @(resolve-bootstrap! 'p15-s23-stage2-native-data-map-insert-missing)
       :native-data-map-assoc @(resolve-bootstrap! 'p15-s23-stage2-native-data-map-assoc)
       :native-datum-list @(resolve-bootstrap! 'p15-s23-stage2-builtin-native-datum-list)
       :native-traversal-items @(resolve-bootstrap! 'p15-s23-stage2-native-traversal-items)
       :native-list-prepend-vector @(resolve-bootstrap! 'p15-s23-stage2-native-list-prepend-vector)
       :native-map-entry-list @(resolve-bootstrap! 'p15-s23-stage2-native-map-entry-list)
       :native-list-to-set @(resolve-bootstrap! 'p15-s23-stage2-native-list-to-set)
       :native-entry-list-to-map @(resolve-bootstrap! 'p15-s23-stage2-builtin-native-entry-list-to-map)
       :native-data-entry-list-to-map @(resolve-bootstrap! 'p15-s23-stage2-builtin-native-data-entry-list-to-map)
       :scalar-id-member? @(resolve-bootstrap! 'p15-s23-stage2-scalar-id-member?)
       :exact-integer-add @(resolve-bootstrap! 'p15-s23-stage2-builtin-exact-integer-add)
       :exact-integer-subtract @(resolve-bootstrap! 'p15-s23-stage2-builtin-exact-integer-subtract)
       :exact-integer-multiply @(resolve-bootstrap! 'p15-s23-stage2-builtin-exact-integer-multiply)
       :nonnegative-integer-quotient @(resolve-bootstrap! 'p15-s23-stage2-builtin-nonnegative-integer-quotient)
       :nonnegative-integer? @(resolve-bootstrap! 'p15-s23-stage2-builtin-nonnegative-integer?)
       :positive-integer? @(resolve-bootstrap! 'p15-s23-stage2-builtin-positive-integer?)
       :exact-keyword-keys? @(resolve-bootstrap! 'p15-s23-stage2-exact-keyword-keys?)
       :singleton-ordinal-map? @(resolve-bootstrap! 'p15-s23-stage2-singleton-ordinal-map?)
       :sha256-id? @(resolve-bootstrap! 'p15-s23-stage2-sha256-id?)
       :unqualified-symbol? @(resolve-bootstrap! 'p15-s23-stage2-builtin-unqualified-symbol?)
       :qualified-symbol-match-entry? @(resolve-bootstrap! 'p15-s23-stage2-builtin-qualified-symbol-match-entry?)
       :canonical-signed-integer-string? @(resolve-bootstrap! 'p15-s23-stage2-builtin-canonical-signed-integer-string?)
       :bootstrap-native-carrier-header @(resolve-bootstrap! 'p15-s23-stage2-native-carrier-header)
       :bootstrap-native-identical? @(resolve-bootstrap! 'p15-s23-stage2-bootstrap-native-identical?)
       :native-string-utf8-bytes @(resolve-bootstrap! 'p15-s23-stage2-native-string-utf8-bytes)
       :native-to-edn-str @(resolve-bootstrap! 'p15-s23-stage2-native-to-edn-str)
       :native-canonical-edn-str @(resolve-bootstrap! 'p15-s23-stage2-native-canonical-edn-str)
       :native-sha256-hex @(resolve-bootstrap! 'p15-s23-stage2-native-sha256-hex)
       :native-canonical-sha256-id @(resolve-bootstrap! 'p15-s23-stage2-native-canonical-sha256-id)
       :native-codepoints->string @(resolve-bootstrap! 'p15-s23-stage2-native-codepoints-to-string)
       :native-codepoints->keyword @(resolve-bootstrap! 'p15-s23-stage2-native-codepoints-to-keyword)
       :native-codepoints->symbol @(resolve-bootstrap! 'p15-s23-stage2-native-codepoints-to-symbol)
       :native-codepoint->char @(resolve-bootstrap! 'p15-s23-stage2-native-codepoint-to-char)})))

(defn- p15-s23-stage2-runtime-execute-function-scoped
  [runtime plan callee args public-invocation-scope]
  (uniform.stage2-plan-compiler/try-execute-function-scoped
   runtime plan callee args public-invocation-scope @p15-s23-stage2-plan-compiler-ops
   #(uniform.runtime/execute-function-scoped
     runtime plan callee args public-invocation-scope (p15-s23-runtime-stage-operations))))

(defn- p15-s23-stage2-require-ordered-profile!
  [plan target]
  (when-let [bad (collection-order/unordered-emitter-instruction plan)]
    (p15-s23-stage2-runtime-executor-fail!
     "P15S23X002" (get-in plan [:source :path]) bad
     {:target target :missing-fact :closed-plan-operation
      :unsupported-operation (:op bad) :reason :missing-source-schedule
      :remediation "Use the ordered stage0 collection profile. This Stage2 emitter cannot certify Map or Set occurrence order."})))

(defn p15-s23-stage2-runtime-execute-function
  [runtime plan callee args]
  (p15-s23-stage2-require-ordered-profile! plan (get-in plan [:module :target]))
  (uniform.runtime/execute-function runtime plan callee args (p15-s23-runtime-stage-operations)))

(defn p15-s23-stage2-runtime-artifact-invoke
  [runtime function args]
  (uniform.runtime/artifact-invoke runtime function args (p15-s23-runtime-stage-operations)))

(defn p15-s23-stage2-runtime-execute-plan
  [runtime plan]
  (p15-s23-stage2-require-ordered-profile! plan (get-in plan [:module :target]))
  (uniform.runtime/execute-plan runtime plan (p15-s23-runtime-stage-operations)))

(def ^:private p15-s23-runtime-stage-operations-map
  {:native-scope! #'declared-reader-bridge/native-scope!
   :module-entry-scope! #'p15-s23-stage2-module-entry-scope!
   :registered-scope? #'declared-reader-bridge/registered-scope?
   :assert-function-entry! #'declared-reader-bridge/assert-function-entry!
   :assert-scoped-function-entry! #'p15-s23-sh07-b51-assert-scoped-function-entry!
   :module-scope? #'p15-s23-stage2-module-scope?
   :fail! #'fail!
   :fail-call-arity! #'p15-s23-stage2-runtime-fail-call-arity!
   :bind-values #'p15-s23-stage2-runtime-bind-values
   :execute-instructions-scoped #'p15-s23-stage2-runtime-execute-instructions-scoped
   :recur-signal? #'p15-s23-stage2-runtime-recur-signal?
   :recur-values #'p15-s23-stage2-runtime-recur-values
   :recur-fail! #'p15-s23-stage2-runtime-recur-fail!
   :module-execute-function #'p15-s23-stage2-module-execute-function
   :execute-function-scoped #'p15-s23-stage2-runtime-execute-function-scoped
   :executor-fail! #'p15-s23-stage2-runtime-executor-fail!
   :execute-function #'p15-s23-stage2-runtime-execute-function
   :execute-instructions #'p15-s23-stage2-runtime-execute-instructions})

(defn- p15-s23-runtime-stage-operations []
  p15-s23-runtime-stage-operations-map)

	(def p15-s23-stage2-runtime-kernel-required-preserves
	  #{:source-spans :diagnostic-codes :instruction-semantics
	    :function-bindings :effects :capabilities :profile
	    :compiler-lineage :artifact-provenance})

	(def p15-s23-stage2-runtime-kernel-required-emits
	  #{:stage2-runtime-kernel-execution-record
	    :uniform-runtime-primitive-record
	    :accepted-output-comparison
	    :rejected-diagnostic-comparison
	    :stage2-runtime-kernel-boundary-record})

	(def p15-s23-stage2-runtime-kernel-required-instructions
	  p15-s23-stage2-runtime-executor-required-instructions)

	;; Declared-input reads are an authenticated Reader bridge, not a generic
	;; runtime primitive.  The executor's builtin table still requires the
	;; symbol, exact arity, and source-authenticated dispatch; the kernel
	;; primitive inventory must not pretend that this host bridge is implemented
	;; by the ordinary Uniform primitive table.
	(def ^:private p15-s23-stage2-runtime-reader-bridge-builtins
	  #{'build-read-declared-input})

	(def p15-s23-stage2-runtime-kernel-diagnostic-messages
	  {"P15S23K001" "P15-S23 stage2 runtime kernel contract is missing"
	   "P15S23K002" "P15-S23 stage2 runtime kernel rule set is incomplete"
	   "P15S23K003" "P15-S23 stage2 runtime kernel accepted output is not equivalent"
	   "P15S23K004" "P15-S23 stage2 runtime kernel rejected diagnostics are not preserved"
	   "P15S23K005" "P15-S23 stage2 runtime kernel evidence links are incomplete"
	   "P15S23K006" "P15-S23 stage2 runtime kernel preservation or emission contract is incomplete"
	   "P15S23K007" "P15-S23 stage2 runtime kernel boundary record is incomplete"
	   "P15S23K008" "P15-S23 stage2 runtime kernel makes an unsupported self-hosting or seed-retirement claim"})

	(def p15-s23-stage2-runtime-kernel-diagnostic-ids
	  ["P15S23K001" "P15S23K002" "P15S23K003" "P15S23K004"
	   "P15S23K005" "P15S23K006" "P15S23K007" "P15S23K008"])

	(defn p15-s23-stage2-runtime-kernel-fail!
	  [id source-path value data]
	  (fail! id
	         (get p15-s23-stage2-runtime-kernel-diagnostic-messages
	              id
	              "P15-S23 stage2 runtime kernel proof failed")
	         (merge {:source-span {:source source-path}
	                 :stage :p15-s23-stage2-runtime-kernel
	                 :diagnostic-family :p15-s23-stage2-runtime-kernel
	                 :value value
	                 :remediation "Keep the runtime kernel authored in Uniform source, prove hosted-core execution and primitive dispatch through the declared kernel boundary, and keep the remaining Clojure verifier/compiler seed boundary explicit."}
	                data)))

	(defn p15-s23-stage2-runtime-kernel-diagnostic-record
	  [source-path id value data]
	  (uniform.runtime/kernel-diagnostic-record
	   #'p15-s23-stage2-runtime-kernel-diagnostic-messages #'str/lower-case
	   source-path id value data))

	(defn p15-s23-stage2-runtime-kernel-rule-record
	  [kernel]
	  (uniform.runtime/kernel-rule-record
	   kernel
	   {:declared-builtin-exact-arities #'p15-s23-sh07-declared-builtin-exact-arities
	    :declared-builtin-contracts #'p15-s23-sh07-declared-builtin-contracts
	    :required-instructions #'p15-s23-stage2-runtime-kernel-required-instructions
	    :builtin-functions #'stage0-builtin-functions
	    :reader-bridge-builtins #'p15-s23-stage2-runtime-reader-bridge-builtins
	    :difference #'set/difference
	    :sort-values #'p15-s23-stage2-sort-values}))
