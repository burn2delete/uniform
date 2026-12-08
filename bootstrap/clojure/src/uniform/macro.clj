(ns
 uniform.macro
 "Uniform macro artifacts and pinned execution; explicit seed operations carry host boundaries."
 (:require
  [clojure.set :as set]
  [clojure.java.io :as io]
  [clojure.string :as str]
  [uniform.c2-pass-cache :as c2-pass-cache]
  [uniform.macro-run-storage :as macro-run-storage]))

(def ^:private ^:dynamic *captured-construction-proof-ok* nil)
(def ^:private invariant-request-hashes-cache (atom {}))

(defn- cached-invariant-request-hashes
  [reader-canonical-hash macro-version profile]
  (let [cache-key [reader-canonical-hash macro-version profile]]
    (or (get @invariant-request-hashes-cache cache-key)
        (let [macro-environment-id
              (reader-canonical-hash
               {:domain :uniform/sh05-bootstrap-macro-environment-v1,
                :macros
                [{:name 'defn,
                  :version macro-version,
                  :phase :macro-expansion,
                  :build-effects [],
                  :capabilities []}]})
              base-policy
              {:granted-build-effects [],
               :generated-profile profile,
               :requested-capabilities [],
               :granted-capabilities [],
               :declared-build-effects [],
               :hidden-captures [],
               :generated-unsafe? false,
               :capture-policy :explicit-only,
               :requested-build-effects [],
               :allowed-profiles [profile],
               :unsafe-declared? false,
               :macro-return-kind :syntax}
              build-policy-id
              (reader-canonical-hash
               {:domain :uniform/sh05-build-policy-v1, :policy base-policy})
              definition-syntax-id
              (reader-canonical-hash
               {:domain :uniform/sh05-defn-macro-definition-v1,
                :macro-version macro-version})
              computed
              {:macro-environment-id macro-environment-id,
               :base-policy base-policy,
               :build-policy-id build-policy-id,
               :definition-syntax-id definition-syntax-id}]
          (swap! invariant-request-hashes-cache
                 (fn [m] (assoc (if (>= (count m) 32) {} m) cache-key computed)))
          computed))))

(def
 ^{:private true} namespace-contract
 '{:owner-call-resolution
   {:operations [boundary-fail! execute-plan! raise-rejection! contain-operation!]
    :evaluation :per-use-before-arguments :var-ports :current-callable-root
    :other-callable-ports :unchanged :input-port-changed? false
    :operation-parameter-call-changed? false :admission-check-added? false
    :test-owner uniform.macro.owner-calls-test}
   :native-construction-contract
   {:governing-contracts [D1 D2 D3 D8 D9 L4 L12 L16 SAFE12 C1 C3 C4 C15 TEST2]
    :boundary :native-c4-artifact-construction-and-identity
    :inputs [:source-path :native-module :overrides :native-c3-artifact :hosted-macro-artifact
             :projection-var-map :document-var :diagnostic-catalog-var :coverage-var
             :validation-var :proof-var :identity-var :digest-var]
    :outputs [:native-c4-artifact :native-trace-hash :native-artifact-id :owner-refusal]
    :projection-ports [:c4-expansion-input :c4-macro-environment :c4-expanded-syntax-stream :c4-trace-records :c4-macro-safety-declarations :c4-expansion-cache-key :c4-hygiene-capture-records :c4-build-effect-log :c4-generated-origin-source-map :c4-trace-replay-report :c4-macro-safety-report]
    :preserves [:projection-order :field-position-config-reads :callee-before-arguments
                :validation-before-proof :validation-before-final-identity :source-provenance
                :identity-preimages :returning-refusals :exception-identity]
    :depends-on [] :consumed-by [uniform.bootstrap]
    :test-owner uniform.macro.native-reports-test :source-prefix-owner uniform.bootstrap
    :unsupported [:source-admission :source-authentication :canonical-c4 :canonical-c15
                  :build-grant-authority :replay-authority :migration :self-hosting :release]}
   :native-diagnostic-policy-contract
   {:governing-contracts [D1 D2 D3 D8 D9 L4 L12 L16 SAFE12 C1 C4 C15 TEST2]
    :boundary :native-c4-diagnostic-policy-and-context
    :inputs [:native-module-metadata :rule :source-path :subject :extra-facts
             :message-var :span-var :document-var :failure-var :override-diagnostics-var]
    :outputs [:native-source-overrides :diagnostic-message :owner-published-c4-diagnostic]
    :diagnostics [C4-NOT-MACRO C4-RETURN C4-DEPTH C4-SIZE C4-BUILD-EFFECT C4-HYGIENE
                  C4-CAPTURE C4-GENERATED-UNSAFE C4-PROFILE C4-TRACE]
    :preserves [:catalog-order :source-provenance :span-precedence :extra-fact-precedence
                :callee-before-arguments :field-position-config-reads :exception-identity]
    :depends-on [] :consumed-by [uniform.bootstrap]
    :publication-owner uniform.bootstrap :test-owner uniform.macro.native-reports-test
    :source-execution? false :source-authentication? false
    :unsupported [:canonical-c15 :redaction :diagnostic-streams :canonical-c4
                  :migration :self-hosting :release]}
   :native-report-contract
   {:governing-contracts [D1 D2 D3 D8 D9 L4 L12 L16 C1 C4 C15 TEST2]
    :boundary :native-c4-proof-predicates-and-ordered-refusals
    :inputs [:native-macro-artifact :diagnostic-catalog-var :proof-var :failure-var]
    :outputs [:unchanged-native-proof-map :complete-or-owner-refusal]
    :diagnostics [C4-RETURN C4-TRACE C4-HYGIENE C4-BUILD-EFFECT C4-GENERATED-UNSAFE]
    :preserves [:native-truthiness :vacuous-predicates :refusal-order :source-provenance :owner-exceptions]
    :depends-on [] :consumed-by [uniform.bootstrap]
    :test-owner uniform.macro.native-reports-test
    :authenticates? false :certifies? false
    :unsupported [:source-execution :canonical-c4 :grant-validation :replay-validation :migration :self-hosting :release]}
   :public-api
   {native-artifact-id {:arglists ([value digest-var]) :operation-inputs []},
    assemble-native-artifact
    {:arglists ([source-path module overrides c3-artifact macro-artifact projections
                 document-var diagnostic-ids-var rejected-designs-var validate-var proof-var identity-var])
     :operation-inputs []},
    c4-macro-diagnostic-ids {:arglists nil :operation-inputs []},
    c4-macro-governing-document {:arglists nil :operation-inputs []},
    c4-macro-rejected-designs {:arglists nil :operation-inputs []},
    c4-macro-override-diagnostics {:arglists nil :operation-inputs []},
    source-overrides {:arglists ([module]) :operation-inputs []},
    diagnostic-message {:arglists ([id]) :operation-inputs []},
    emit-native-diagnostic!
    {:arglists ([id source-path subject extra message-var span-var document-var failure-var])
     :operation-inputs []},
    validate-native-overrides!
    {:arglists ([source-path overrides diagnostics-var span-var failure-var]) :operation-inputs []},
    native-capability-proof
    {:arglists ([artifact diagnostic-ids-var]), :operation-inputs []},
    validate-native!
    {:arglists ([source-path artifact proof-var failure-var]), :operation-inputs []},
    source-eligible?
    {:arglists ([source-path module forms operations]),
     :operation-inputs
     [:sh05-authoritative-compiler-source-path?
      :sh05-form-contains-legacy-macro-position?]},
    assemble
    {:arglists
     ([source-path c3-artifact legacy? invocation operations]
      [source-path c3-artifact legacy? invocation operations source-mode]),
     :operation-inputs
     [:input
      :c3-syntax-validate!
      :p15-s23-stage2-sh02-descriptor-envelope
      :p15-s23-stage2-sh02-descriptor-envelope-verify!
      :parse-module
      :sh03-reader-authenticated-envelope-options
      :sh05-authenticated-c3-parent!
      :sh05-authenticated-source-snapshot!
      :sh05-deep-merge
      :sh05-default-macro-request
      :sh05-defn-form?
      :sh05-expanded-graph
      :sh05-expanded-syntax-object
      :sh05-expanded-syntax-stream-id
      :sh05-macro-artifact-id
      :sh05-macro-artifact-verification
      :sh05-macro-boundary-fail!
      :sh05-macro-capability-based-proof-for-construction
      :sh05-macro-current-binding!
      :sh05-macro-envelope-summary
      :sh05-macro-sh02-descriptor
      :sh05-macro-trace-id
      :sh05-package-trace
      :sh05-run-macro-request!
      :sh05-source-snapshot-stable!
      :sh05-source-syntax-stream]},
    path-neutral-value
    {:arglists ([value operations]),
     :operation-inputs [:sh05-path-neutral-semantic-value]},
    source-snapshot!
    {:arglists ([source-path c2-artifact phase legacy? operations]),
     :operation-inputs [:sh05-macro-boundary-fail!]},
    merge-request
    {:arglists ([left right operations]),
     :operation-inputs [:sh05-deep-merge]},
    current-plan-binding!
    {:arglists
     ([request-source operations]
      [request-source operations source-mode]),
     :operation-inputs
     [:input
      :sh05-macro-boundary-fail!
       :sh05-macro-build-binding!
      :sh05-macro-plan-identities
      :sh05-macro-read-pinned-source!]},
    resolve-expansion-template!
    {:arglists
     ([source-path expansion-template resolved-digests operations]),
     :operation-inputs [:sh05-macro-boundary-fail!]},
    expand
    {:arglists ([source-path binding request operations]),
     :operation-inputs
     [:sh05-contain-coordinator-operation!
      :sh05-macro-boundary-fail!
      :sh05-macro-execute!
      :sh05-macro-raise-rejection!
      :sh05-macro-resolve-digests!
      :sh05-resolve-expansion-template!]},
    expanded-form
    {:arglists ([form operations]),
     :operation-inputs [:sh05-defn-form?]},
    artifact-payload
    {:arglists ([artifact operations]),
     :operation-inputs
     [:sh05-macro-run-semantic-summary
      :sh05-ordered-identity-chunks
      :sh05-path-neutral-semantic-value]},
    compiler-source-path?
    {:arglists ([source-path operations]),
     :operation-inputs [:sh05-macro-resolve-source-path]},
    identity-chunks
    {:arglists ([values projector operations]),
     :operation-inputs [:input]},
    boundary-fail!
    {:arglists
     ([rule source-path missing-field observed facts operations]),
     :operation-inputs [:input :c4-macro-fail! :source-span]},
    trace-identity-input
    {:arglists ([trace operations]),
     :operation-inputs [:sh05-ordered-identity-chunks]},
    c4-artifact-id
    {:arglists ([artifact operations]),
     :operation-inputs
     [:reader-canonical-hash :sh05-c4-compatibility-identity-input]},
    defmacro-form? {:arglists ([form]), :operation-inputs []},
    defn-form? {:arglists ([form]), :operation-inputs []},
    request
    {:arglists
     ([source-path c3-artifact module syntax form operations]
      [source-path c3-artifact module syntax form operations request-context]),
     :operation-inputs
     [:input :reader-canonical-hash :sh05-semantic-component-id]},
    source-stable!
    {:arglists ([source-path before c2-artifact legacy? operations]),
     :operation-inputs
     [:sh05-authenticated-source-snapshot!
      :sh05-macro-boundary-fail!]},
    resolve-digest-preimage!
    {:arglists ([source-path request resolved-digests operations]),
     :operation-inputs [:sh05-macro-boundary-fail!]},
    contain-operation!
    {:arglists ([source-path responsibility operation operations]),
     :operation-inputs [:input :sh05-macro-boundary-fail!]},
    expanded-syntax-object
    {:arglists ([syntax form run operations]),
     :operation-inputs [:sh05-expanded-form]},
    expanded-graph-valid? {:arglists ([graph]), :operation-inputs []},
    raise-rejection!
    {:arglists ([source-path raw resolved-digests operations]),
     :operation-inputs
     [:c4-macro-fail! :sh05-macro-boundary-fail! :source-span]},
    run-summary {:arglists ([run]), :operation-inputs []},
    plan-identities
    {:arglists ([plan operations]),
     :operation-inputs [:input :sh05-macro-compute-plan-identities]},
    envelope-summary
    {:arglists ([artifact operations]),
     :operation-inputs [:sh05-ordered-identity-chunks]},
    artifact-id
    {:arglists ([artifact operations]),
     :operation-inputs
     [:p15-s23-c6c10-canonical-digest
      :sh05-macro-artifact-identity-input]},
    semantic-component-id
    {:arglists ([call-site-syntax-id role value operations]),
     :operation-inputs
     [:reader-canonical-hash :sh04-syntax-strip-host-metadata]},
    source-syntax-stream
    {:arglists ([c3-artifact]), :operation-inputs []},
    execute-plan!
    {:arglists ([source-path binding function arguments operations]),
     :operation-inputs
     [:p15-s23-stage2-runtime-execute-function
      :sh04-syntax-strip-host-metadata
      :sh05-macro-boundary-fail!]},
    read-pinned-plan-source!
    {:arglists
     ([request-source operations]
      [request-source operations source-mode]),
     :operation-inputs
     [:input
      :sh05-macro-boundary-fail!
      :sh05-macro-resolve-source-path
      :sh03-reader-strict-source-text!
      :sha256-bytes-hex]},
    resolve-plan-source-path
    {:arglists ([operations]),
     :operation-inputs
     [:input :p15-s23-stage2-compiler-artifact-source-path]},
    artifact-identity-input
    {:arglists ([artifact operations]),
     :operation-inputs [:sh05-macro-artifact-semantic-payload]},
    expanded-graph
    {:arglists ([expanded-stream trace]), :operation-inputs []},
    legacy-position?
    {:arglists ([form operations]),
     :operation-inputs [:sh05-form-contains-legacy-macro-position?]},
    stream-id
    {:arglists ([source-path expanded-stream operations]),
     :operation-inputs
     [:p15-s23-c6c10-canonical-digest
      :sh05-expanded-syntax-stream-identity-input]},
    stream-identity-input
    {:arglists ([expanded-stream operations]),
     :operation-inputs [:sh05-ordered-identity-chunks]},
    resolve-digests!
    {:arglists ([source-path digest-requests operations]),
     :operation-inputs
     [:p15-s23-c6c10-canonical-digest
      :sh05-macro-boundary-fail!
      :sh05-resolve-request-preimage!]},
    envelope-descriptor
    {:arglists ([source-path binding summary operations]),
     :operation-inputs [:input :p15-s23-c6c10-canonical-digest]},
    trace-record
    {:arglists ([run profile target]), :operation-inputs []},
    trace-id
    {:arglists ([source-path trace operations]),
     :operation-inputs
     [:p15-s23-c6c10-canonical-digest
      :sh05-macro-trace-identity-input]},
    compute-plan-identities
    {:arglists ([plan operations]),
     :operation-inputs
     [:input
      :p15-s23-c11-mir-digest
      :p15-s23-stage2-compiler-artifact-semantic-input]},
    compile-source
    {:arglists ([source-path source-text operations]),
     :operation-inputs
     [:compiler-c2-reader-source-artifact
      :compiler-c4-stage0-legacy-source-artifact
      :parse-module
      :sh05-bounded-authoritative-source?
      :sh05-c4-compatibility-artifact
      :sh05-macro-source-artifact]},
    c4-artifact
    {:arglists ([_source-path sh05 operations]),
     :operation-inputs [:input :sh05-c4-compatibility-artifact-id]},
    replay-report
    {:arglists
     ([source-path boundary operations]
      [source-path boundary invocation operations]
      [source-path boundary invocation source-mode operations]),
     :operation-inputs
     [:sh05-macro-current-binding! :sh05-macro-execute!]},
    c4-identity-input {:arglists ([artifact]), :operation-inputs []},
    accept-syntax-parent!
    {:arglists ([source-path c3-artifact operations]),
     :operation-inputs [:c3-artifact-id :sh05-macro-boundary-fail!]},
    build-plan-binding!
    {:arglists
     ([request-source operations]
      [request-source operations source-mode]),
     :operation-inputs
     [:input
      :c-backend-canonical-value
      :c-backend-stage2-plan-emitter-source-rule!
      :p15-s23-stage2-compiler-artifact-plan
      :sh05-macro-boundary-fail!
      :sh05-macro-compute-plan-identities
      :sh05-macro-read-pinned-source!
      :sha256-hex]},
    verify
    {:arglists
     ^{:line 64, :column 29}
     ([artifact allow-missing-proof? invocation operations]
      [artifact allow-missing-proof? invocation source-mode operations]),
     :operation-inputs
     [:input
      :c3-artifact-id
      :c3-syntax-capability-proof
      :c3-syntax-stream-reader-products-authentic?
      :p15-s23-stage2-sh02-descriptor-envelope-verify!
      :parse-module
      :sh03-reader-authenticated-envelope-options
      :sh05-defn-form?
      :sh05-expanded-graph
      :sh05-expanded-graph-valid?
      :sh05-expanded-syntax-object
      :sh05-expanded-syntax-stream-id
      :sh05-macro-artifact-id
      :sh05-macro-current-binding!
      :sh05-macro-envelope-summary
      :sh05-macro-uniform-verifier-report
      :sh05-macro-sh02-descriptor
      :sh05-macro-trace-id
      :sh05-package-trace
      :sh05-source-syntax-stream]}},
   :operation-inputs
   [:c-backend-canonical-value
    :c-backend-stage2-plan-emitter-source-rule!
    :c3-artifact-id
    :c3-syntax-capability-proof
    :c3-syntax-stream-reader-products-authentic?
    :c3-syntax-validate!
    :c4-macro-fail!
    :compiler-c2-reader-source-artifact
    :compiler-c4-stage0-legacy-source-artifact
    :input
    :p15-s23-c11-mir-digest
    :p15-s23-c6c10-canonical-digest
    :p15-s23-stage2-compiler-artifact-plan
    :p15-s23-stage2-compiler-artifact-semantic-input
    :p15-s23-stage2-compiler-artifact-source-path
    :p15-s23-stage2-runtime-execute-function
    :p15-s23-stage2-sh02-descriptor-envelope
    :p15-s23-stage2-sh02-descriptor-envelope-verify!
    :parse-module
    :reader-canonical-hash
    :sh03-reader-authenticated-envelope-options
    :sh04-syntax-strip-host-metadata
    :sh05-authenticated-c3-parent!
    :sh05-authenticated-source-snapshot!
    :sh05-authoritative-compiler-source-path?
    :sh05-bounded-authoritative-source?
    :sh05-c4-compatibility-artifact
    :sh05-c4-compatibility-artifact-id
    :sh05-c4-compatibility-identity-input
    :sh05-contain-coordinator-operation!
    :sh05-deep-merge
    :sh05-default-macro-request
    :sh05-defn-form?
    :sh05-expanded-form
    :sh05-expanded-graph
    :sh05-expanded-graph-valid?
    :sh05-expanded-syntax-object
    :sh05-expanded-syntax-stream-id
    :sh05-expanded-syntax-stream-identity-input
    :sh05-form-contains-legacy-macro-position?
    :sh05-macro-artifact-id
    :sh05-macro-artifact-identity-input
    :sh05-macro-artifact-semantic-payload
    :sh05-macro-artifact-verification
    :sh05-macro-boundary-fail!
    :sh05-macro-capability-based-proof-for-construction
    :sh05-macro-build-binding!
    :sh05-macro-compute-plan-identities
    :sh05-macro-current-binding!
    :sh05-macro-envelope-summary
    :sh05-macro-execute!
    :sh05-macro-uniform-verifier-report
    :sh05-macro-plan-identities
    :sh05-macro-raise-rejection!
    :sh05-macro-read-pinned-source!
    :sh05-macro-resolve-digests!
    :sh05-macro-resolve-source-path
    :sh03-reader-strict-source-text!
    :sh05-macro-run-semantic-summary
    :sh05-macro-sh02-descriptor
    :sh05-macro-source-artifact
    :sh05-macro-trace-id
    :sh05-macro-trace-identity-input
    :sh05-ordered-identity-chunks
    :sh05-package-trace
    :sh05-path-neutral-semantic-value
    :sh05-resolve-expansion-template!
    :sh05-resolve-request-preimage!
    :sh05-run-macro-request!
    :sh05-semantic-component-id
    :sh05-source-snapshot-stable!
    :sh05-source-syntax-stream
    :sha256-bytes-hex
    :sha256-hex
    :source-span],
   :dependency-direction
   {:requires
    [clojure.core
     clojure.java.io
     clojure.set
     clojure.string
     uniform.c2-pass-cache
     uniform.macro-run-storage],
    :forbidden [uniform.bootstrap uniform.cli uniform.release],
    :host-operations :explicit-seed-ports},
   :governing-contracts
   ["D1"
    "D2"
    "D3"
    "D9"
    "L4"
    "L12"
    "L16"
    "SAFE12"
    "C1"
    "C3"
    "C4"
    "C15"],
   :seed-inputs
   [:c4-macro-diagnostic-ids
    :c4-macro-governing-document
    :sh05-identity-chunk-width
    :sh05-macro-adapter-contract
    :sh05-macro-artifact-keys
    :sh05-macro-cached-binding
    :sh05-macro-envelope-stage
    :sh05-macro-expected-function-count
    :sh05-macro-expected-function-names-hash
    :sh05-macro-expected-function-shapes-hash
    :sh05-macro-expected-functions-semantic-hash
    :sh05-macro-expected-plan-semantic-hash
    :sh05-macro-expected-source-byte-count
    :sh05-macro-expected-source-content-hash
    :sh05-macro-pinned-plan-identities
    :sh05-macro-public-function-hashes
    :sh05-macro-public-function-shapes
    :sh05-macro-sealed-artifact-kind
    :sh05-macro-source-relative-path
    :sh05-macro-version],
   :unsupported
   [:legacy-macro-engine
    :full-macro-accounting-removal
    :release
    :migration
    :self-hosting
    :seed-retirement],
   :artifact-inputs
   [:pinned-uniform-source
    :compiler-plan
    :syntax-request
    :ordered-digest-requests
    :explicit-seed-operations
    :authenticated-c3-artifact
    :current-source-snapshot
    :expanded-syntax
    :macro-artifact],
   :namespace uniform.macro,
   :diagnostic-ownership
   {:stage :macro-expansion,
    :document "C4",
    :rules ["C4-TRACE" "C4-RETURN" "C4-DEPTH"],
    :interruption :preserved,
    :host-errors :contained},
   :artifact-outputs
   [:plan-binding
    :resolved-expansion
    :ordered-digests
    :template-verification
    :resolved-verification
    :macro-artifact
    :expanded-syntax
    :trace
    :envelope-descriptor
    :verification-report],
   :contract-boundary :uniform-macro-artifacts-and-pinned-execution})

(defn- owner-function
  "Capture a supplied Var before call arguments; retain other callable values."
  [operation]
  (if (var? operation) (deref operation) operation))

(def c4-macro-diagnostic-ids
  ["C4-NOT-MACRO"
   "C4-RETURN"
   "C4-DEPTH"
   "C4-SIZE"
   "C4-BUILD-EFFECT"
   "C4-HYGIENE"
   "C4-CAPTURE"
   "C4-GENERATED-UNSAFE"
   "C4-PROFILE"
   "C4-TRACE"])

(def c4-macro-governing-document
  "docs/phase-06-compiler-architecture/083-c4-macro-expansion-engine-design.md")

(def c4-macro-rejected-designs
  [{:diagnostic "C4-NOT-MACRO"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-not-macro.uform"
    :rejected-design :invalid-macro-invocation}
   {:diagnostic "C4-RETURN"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-return.uform"
    :rejected-design :macro-output-not-syntax}
   {:diagnostic "C4-DEPTH"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-depth.uform"
    :rejected-design :unbounded-expansion}
   {:diagnostic "C4-SIZE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-size.uform"
    :rejected-design :unbounded-expansion-size}
   {:diagnostic "C4-BUILD-EFFECT"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-build-effect.uform"
    :rejected-design :ambient-host-authority}
   {:diagnostic "C4-HYGIENE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-hygiene.uform"
    :rejected-design :hygiene-violation}
   {:diagnostic "C4-CAPTURE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-capture.uform"
    :rejected-design :illegal-authority-capture}
   {:diagnostic "C4-GENERATED-UNSAFE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-generated-unsafe.uform"
    :rejected-design :generated-unsafe-without-safe6}
   {:diagnostic "C4-PROFILE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-profile.uform"
    :rejected-design :generated-profile-bypass}
   {:diagnostic "C4-TRACE"
    :fixture "bootstrap/clojure/fixtures/rejected/compiler-c4-trace.uform"
    :rejected-design :unreplayable-expansion-trace}])

(def c4-macro-override-diagnostics
  {:not-macro "C4-NOT-MACRO"
   :return "C4-RETURN"
   :depth "C4-DEPTH"
   :size "C4-SIZE"
   :build-effect "C4-BUILD-EFFECT"
   :hygiene "C4-HYGIENE"
   :capture "C4-CAPTURE"
   :generated-unsafe "C4-GENERATED-UNSAFE"
   :profile "C4-PROFILE"
   :trace "C4-TRACE"})

(defn source-overrides
  [module]
  (get-in module [:metadata :compiler :c4-macro] {}))

(defn diagnostic-message
  [id]
  (case id
    "C4-NOT-MACRO" "macro invocation is invalid or unavailable"
    "C4-RETURN" "macro output is not valid syntax"
    "C4-DEPTH" "macro expansion was recursive or exceeded a host containment boundary"
    "C4-SIZE" "historical macro expansion-size compatibility diagnostic"
    "C4-BUILD-EFFECT" "macro used undeclared or ungranted build effects"
    "C4-HYGIENE" "macro expansion violates hygiene"
    "C4-CAPTURE" "macro expansion captures a binding illegally"
    "C4-GENERATED-UNSAFE" "macro generated unsafe code without required metadata"
    "C4-PROFILE" "macro generated code illegal for the caller profile"
    "C4-TRACE" "macro expansion trace is not replayable"
    "macro expansion engine failed"))

(defn emit-native-diagnostic!
  [id source-path subject extra message-var span-var document-var failure-var]
  ((owner-function failure-var) id
         ((owner-function message-var) id)
         (merge {:source-span (or (:source-span subject)
                                  (:call-span subject)
                                  ((owner-function span-var) source-path 0))
                 :diagnostic-family :c4-macro-expansion
                 :stage :macro-expansion
                 :document-id "C4"
                 :expected-document @document-var
                 :macro (:macro subject)
                 :macro-version (:macro-version subject)
                 :definition-span (:definition-span subject)
                 :call-site-span (:call-span subject)
                 :generated-span (:generated-span subject)
                 :active-profile (:profile subject)
                 :target (:target subject)
                 :build-effects (:build-effects subject)
                 :capabilities (:capabilities subject)
                 :hygiene-context (:hygiene subject)
                 :remediation "Rebuild macro expansion with syntax-object inputs and outputs, authorized build effects, visible hygiene, generated-origin links, replayable traces, and downstream safety checks."}
                extra)))

(defn validate-native-overrides!
  [source-path overrides diagnostics-var span-var failure-var]
  (when-let [fail-kind (:fail overrides)]
    (when-let [id (get @diagnostics-var fail-kind)]
      ((owner-function failure-var) id source-path
                      {:source-span ((owner-function span-var) source-path 0)
                       :macro (symbol (str "fixture/" (name fail-kind)))
                       :macro-version "fixture"
                       :profile :hosted
                       :target :jvm
                       :build-effects #{}
                       :capabilities #{}
                       :hygiene {:marks []}}
                      {:missing-fields [fail-kind]}))))

(defn native-artifact-id
  [value digest-var]
  (str "sha256:" ((owner-function digest-var) (pr-str value))))

(defn assemble-native-artifact
  [source-path module overrides c3-artifact macro-artifact projections
   document-var diagnostic-ids-var rejected-designs-var validate-var proof-var identity-var]
  (let [expansion-input ((owner-function (:c4-expansion-input projections)) module c3-artifact macro-artifact)
        macro-environment ((owner-function (:c4-macro-environment projections)) macro-artifact)
        expanded-stream ((owner-function (:c4-expanded-syntax-stream projections)) macro-artifact)
        trace-records ((owner-function (:c4-trace-records projections)) macro-artifact)
        safety-declarations ((owner-function (:c4-macro-safety-declarations projections)) macro-environment)
        cache-key ((owner-function (:c4-expansion-cache-key projections)) expansion-input trace-records)
        artifact-base
        {:kind :uniform/stage0-c4-macro-expansion-artifact
         :task "P06-D083"
         :document-set ["C4"]
         :governing-document @document-var
         :pass {:name :c4-macro-expansion-engine
                :input :c3-syntax-object-artifact
                :output :expanded-syntax-with-macro-proof
                :requires [:syntax-object-graph :macro-environment
                           :build-grants :target-manifest]
                :preserves [:source-spans :generated-origin :hygiene
                            :metadata :profile :safety-metadata]
                :emits [:expanded-syntax-stream :macro-expansion-trace
                        :hygiene-capture-records :build-effect-log
                        :macro-safety-declarations
                        :generated-origin-source-map
                        :expansion-cache-key :expansion-diagnostics]
                :rejects @diagnostic-ids-var}
         :source-overrides overrides
         :c3-syntax-object-artifact
         (select-keys c3-artifact [:kind :artifact-id :syntax-object-stream
                                   :syntax-verification-report])
         :macro-expansion-input expansion-input
         :macro-environment macro-environment
         :expanded-syntax-stream expanded-stream
         :macro-expansion-trace trace-records
         :hygiene-capture-records ((owner-function (:c4-hygiene-capture-records projections)) trace-records)
         :build-effect-log ((owner-function (:c4-build-effect-log projections)) module trace-records)
         :macro-safety-declarations safety-declarations
         :generated-origin-source-map ((owner-function (:c4-generated-origin-source-map projections))
                                       trace-records expanded-stream)
         :expansion-cache-key cache-key
         :trace-replay-report ((owner-function (:c4-trace-replay-report projections)) trace-records cache-key)
         :macro-safety-report ((owner-function (:c4-macro-safety-report projections)) trace-records
                                                      safety-declarations)
         :self-hosting-comparison-inputs
         {:artifact :uniform/macro-self-hosting-comparison-inputs
          :seed-trace-hash ((owner-function identity-var) trace-records)
          :uniform-trace-slot :pending-self-host
          :status :ready}
         :rejected-design-coverage @rejected-designs-var
         :diagnostics []}
        _ ((owner-function validate-var) source-path artifact-base)
        capability-proof ((owner-function proof-var) artifact-base)
        conformance {:documents ["C4"]
                     :task "P06-D083"
                     :required-diagnostic-ids @diagnostic-ids-var
                     :input-output-status :complete
                     :trace-status :complete
                     :hygiene-status :complete
                     :build-effect-status :complete
                     :generated-origin-status :complete
                     :generated-unsafe-status :complete
                     :cache-replay-status :complete
                     :self-hosting-comparison-status :ready
                     :diagnostic-status :complete
                     :status :complete}
        artifact (assoc artifact-base
                        :capability-based-proof capability-proof
                        :c4-macro-results conformance)]
    (assoc artifact :artifact-id ((owner-function identity-var) artifact))))

(defn native-capability-proof
  [artifact diagnostic-ids-var]
  (let [trace-records (:macro-expansion-trace artifact)
        diagnostics (set (map :diagnostic (:rejected-design-coverage artifact)))
        cache-key (:expansion-cache-key artifact)
        replay (:trace-replay-report artifact)
        safety (:macro-safety-report artifact)
        build-log (:build-effect-log artifact)]
    {:syntax-input-output-valid?
     (boolean (and (seq (get-in artifact [:c3-syntax-object-artifact
                                          :syntax-object-stream]))
                   (seq (:expanded-syntax-stream artifact))))
     :deterministic-expansion-trace?
     (boolean (and (seq trace-records)
                   (every? #(and (re-find #"^sha256:" (str (first (:output-syntax %))))
                                 (:macro-version %))
                           trace-records)))
     :hygiene-and-capture-recorded?
     (boolean (and (seq (:hygiene-capture-records artifact))
                   (every? #(contains? % :hygiene) trace-records)))
     :build-effects-authorized?
     (every? #(#{:granted :not-required} (:authorization %))
             (:records build-log))
     :generated-origin-present?
     (every? #(seq (:generated-origin %)) trace-records)
     :generated-unsafe-checked?
     (boolean (and (= :complete (:status safety))
                   (seq (:generated-unsafe safety))))
     :cache-replay-guarded?
     (boolean (and (re-find #"^sha256:" (:hash cache-key))
                   (= :passed (:status replay))))
     :diagnostics-covered?
     (= (set (deref diagnostic-ids-var)) diagnostics)
     :self-hosting-comparison-ready?
     (= :ready (get-in artifact [:self-hosting-comparison-inputs :status]))
     :status :complete}))

(defn validate-native!
  [source-path artifact proof-var failure-var]
  (let [proof ((deref proof-var) artifact)]
    (doseq [[field id] [[:syntax-input-output-valid? "C4-RETURN"]
                        [:deterministic-expansion-trace? "C4-TRACE"]
                        [:hygiene-and-capture-recorded? "C4-HYGIENE"]
                        [:build-effects-authorized? "C4-BUILD-EFFECT"]
                        [:generated-origin-present? "C4-TRACE"]
                        [:generated-unsafe-checked? "C4-GENERATED-UNSAFE"]
                        [:cache-replay-guarded? "C4-TRACE"]
                        [:diagnostics-covered? "C4-TRACE"]
                        [:self-hosting-comparison-ready? "C4-TRACE"]]]
      (when-not (get proof field)
        ((deref failure-var) id source-path {:stage :macro-expansion}
                        {:missing-fields [field]}))))
  :complete)

(def ^{:private true} macro-operation-owner (ThreadLocal.))
(def ^{:private true, :dynamic true} *macro-operation-context* nil)
(declare build-plan-binding!)

(defn-
 valid-macro-operation-context?
 [context]
 (let [state (.get macro-operation-owner)
       context-value (when (instance? clojure.lang.IAtom context) @context)
       active (get context-value :active)]
  (and
   (instance? clojure.lang.IAtom context)
   (map? state)
   (identical? context (:context state))
   (instance? clojure.lang.IAtom active)
   (true? @active)
   (= (.getId (Thread/currentThread))
      (:owner-thread-id context-value)))))

(defn-
 operation-fingerprint
 [operations]
 (mapv
  (fn
   [[key operation]]
   [key (if (instance? clojure.lang.Var operation) @operation operation)])
  (sort-by
   (comp str key)
   (concat
    operations
    [(clojure.lang.MapEntry/create
      ::build-plan-binding!
      #'build-plan-binding!)]))))

(defn-
 same-operation-fingerprint?
 [expected operations]
 (let [actual (operation-fingerprint operations)]
  (and
   (= (mapv first expected) (mapv first actual))
   (every?
    (fn
     [[[expected-key expected-operation]
       [actual-key actual-operation]]]
     (and (= expected-key actual-key)
          (identical? expected-operation actual-operation)))
    (map vector expected actual)))))

(defn-
 source-identity
 [source]
 (select-keys source [:source-path :source-byte-count :source-content-hash]))

(defn-
 with-macro-operation
 [source-path source-mode operations thunk]
 (if
  *macro-operation-context*
  (if
   (valid-macro-operation-context? *macro-operation-context*)
   (thunk)
   ((.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
    "C4-TRACE"
    source-path
    :current-macro-operation-context
    *macro-operation-context*
    {:source-mode source-mode}))
  (let [previous-state (.get macro-operation-owner)
        context (atom {:source-path source-path,
                       :source-mode source-mode,
                       :operation-fingerprint (operation-fingerprint operations),
                       :owner-thread-id (.getId (Thread/currentThread)),
                       :active (atom true)})]
    (.set macro-operation-owner {:context context})
    (binding [*macro-operation-context* context]
      (try
        (thunk)
        (finally
          (let [active (:active @context)]
            (when (instance? clojure.lang.IAtom active)
              (reset! active false)))
          (if previous-state
            (.set macro-operation-owner previous-state)
            (.remove macro-operation-owner))))))))

(defn
 boundary-fail!
 [rule source-path missing-field observed facts operations]
 (let
  [input
   ^{:line 61, :column 54}
   (.valAt ^clojure.lang.ILookup operations :input)
   c4-macro-fail!
   (.valAt ^clojure.lang.ILookup operations :c4-macro-fail!)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)]
  ((owner-function c4-macro-fail!)
   rule
   source-path
   {:source-span ((owner-function source-span) source-path 0),
    :macro 'uniform.core/defn,
    :macro-version (input :sh05-macro-version),
    :profile :meta,
    :target :jvm,
    :build-effects [],
    :capabilities [],
    :hygiene {:marks [], :lexical-scopes []}}
   {:severity :error,
    :missing-fields [missing-field],
    :facts (merge {:sh05-boundary :uniform-macro-plan} facts),
    :observed observed})))

(defn
 resolve-plan-source-path
 [operations]
 (let
  [input
   ^{:line 61, :column 54}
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
        (input :sh05-macro-source-relative-path))]
      (if
       (.isFile candidate)
       (.getPath candidate)
       (recur (.getParentFile directory))))))
   (input :sh05-macro-source-relative-path))))

(defn
 read-pinned-plan-source!
 ([request-source operations]
  (read-pinned-plan-source! request-source operations :pinned))
 ([request-source operations source-mode]
  (let
   [input
    ^{:line 61, :column 54}
    (.valAt ^clojure.lang.ILookup operations :input)
    sh05-macro-boundary-fail!
    (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
    sh05-macro-resolve-source-path
    (.valAt
     ^clojure.lang.ILookup operations
     :sh05-macro-resolve-source-path)
    sh03-reader-strict-source-text!
    (.valAt
     ^clojure.lang.ILookup operations
     :sh03-reader-strict-source-text!)
    sha256-bytes-hex
    (.valAt ^clojure.lang.ILookup operations :sha256-bytes-hex)
    requested-source-path
    (sh05-macro-resolve-source-path)
    development-current?
    (= :development-current source-mode)
    current-snapshot
    (do
     (when-not
      (contains? #{:pinned :development-current} source-mode)
      (sh05-macro-boundary-fail!
       "C4-TRACE"
       request-source
       :known-macro-source-mode
       source-mode
       {:allowed-source-modes [:pinned :development-current]}))
     (when development-current?
      (try
       (c2-pass-cache/bounded-source-snapshot! requested-source-path)
       (catch
        InterruptedException
        interrupted
        (.interrupt (Thread/currentThread))
        (throw interrupted))
       (catch
        Exception
        error
        (sh05-macro-boundary-fail!
         "C4-TRACE"
         request-source
         :current-macro-source-readable
         requested-source-path
         {:cause-class (some-> error class .getName),
          :cause-data (ex-data error)})))))
    source-path
    (or (:canonical-path current-snapshot) requested-source-path)
    nio-path
    (.toPath (java.io.File. source-path))
    nofollow
    (into-array
     java.nio.file.LinkOption
     [java.nio.file.LinkOption/NOFOLLOW_LINKS])
    attributes
    (when-not development-current?
     (try
      (java.nio.file.Files/readAttributes
       nio-path
       java.nio.file.attribute.BasicFileAttributes
       nofollow)
      (catch
       Exception
       error
       (sh05-macro-boundary-fail!
        "C4-TRACE"
        request-source
        :pinned-macro-source-readable
        source-path
        {:cause-message (.getMessage error)}))))
    _
    (when-not
     (or
      development-current?
      (and
       attributes
       (.isRegularFile attributes)
       (=
        (long (input :sh05-macro-expected-source-byte-count))
        (.size attributes))))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      request-source
      :exact-pinned-macro-source
      source-path
      {:expected-byte-count
       (input :sh05-macro-expected-source-byte-count),
       :observed-byte-count (when attributes (.size attributes)),
       :source-mode source-mode}))
    bytes
    (if development-current?
     (:bytes current-snapshot)
     (try
      (java.nio.file.Files/readAllBytes nio-path)
      (catch
       Exception
       error
       (sh05-macro-boundary-fail!
        "C4-TRACE"
        request-source
        :pinned-macro-source-bytes
        source-path
        {:cause-message (.getMessage error)}))))
    content-hash
    (if development-current?
     (:bytes-hash current-snapshot)
     (str "sha256:" (sha256-bytes-hex bytes)))]
   (when-not
    (or
     (and development-current?
          (= (:byte-count current-snapshot) (alength bytes)))
     (and (not development-current?)
          attributes
          (.isRegularFile attributes)
          (= (.size attributes) (alength bytes))))
    (sh05-macro-boundary-fail!
     "C4-TRACE"
     request-source
     (if development-current?
       :current-macro-source-size
       :exact-pinned-macro-source)
     source-path
     {:observed-content-hash content-hash,
      :observed-byte-count (alength bytes),
      :observed-file-byte-count (when attributes (.size attributes)),
      :source-mode source-mode}))
   (when-not
    (or
     development-current?
     (and
      (= (input :sh05-macro-expected-source-byte-count) (alength bytes))
      (= (input :sh05-macro-expected-source-content-hash) content-hash)))
    (sh05-macro-boundary-fail!
     "C4-TRACE"
     request-source
     :pinned-macro-source-identity
     source-path
     {:observed-content-hash content-hash,
      :observed-byte-count (alength bytes)}))
   (cond->
    {:source-path source-path,
     :source-text
     (if development-current?
       (sh03-reader-strict-source-text! request-source source-path bytes)
       (String. bytes java.nio.charset.StandardCharsets/UTF_8)),
     :source-byte-count (alength bytes),
     :source-content-hash content-hash}
    development-current?
    (assoc :source-mode :development-current)))))

(defn
 compute-plan-identities
 [plan operations]
 (let
  [input
   ^{:line 61, :column 54}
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
    (keys (input :sh05-macro-public-function-hashes))),
   :public-function-shapes
   (select-keys
    shapes
    (keys (input :sh05-macro-public-function-shapes)))}))

(defn
 plan-identities
 [plan operations]
 (let
  [input
   ^{:line 61, :column 54}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh05-macro-compute-plan-identities
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-compute-plan-identities)
   [pinned-plan pinned-identities]
   @(input :sh05-macro-pinned-plan-identities)]
  (if
   (and pinned-plan (identical? pinned-plan plan))
   pinned-identities
   (sh05-macro-compute-plan-identities plan))))

(defn
 build-plan-binding!
 ([request-source operations]
  (build-plan-binding! request-source operations :pinned))
 ([request-source operations source-mode]
 (when-not
  (contains? #{:pinned :development-current} source-mode)
  ((.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   "C4-TRACE"
   request-source
   :known-macro-source-mode
   source-mode
   {:allowed-source-modes [:pinned :development-current]}))
 (let
   [input
   ^{:line 61, :column 54}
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
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   sh05-macro-compute-plan-identities
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-compute-plan-identities)
   sh05-macro-read-pinned-source!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-read-pinned-source!)
   sha256-hex
   (.valAt ^clojure.lang.ILookup operations :sha256-hex)
   development-current?
   (= :development-current source-mode)
   source
   (sh05-macro-read-pinned-source! request-source source-mode)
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
   (sh05-macro-compute-plan-identities raw-plan)
   plan-shape-valid?
   (= (input :sh05-macro-public-function-shapes)
      (:public-function-shapes identities))
   historical-identities-valid?
   (and
    (= (input :sh05-macro-expected-plan-semantic-hash)
       (:plan-semantic-hash identities))
    (= (input :sh05-macro-expected-functions-semantic-hash)
       (:functions-semantic-hash identities))
    (= (input :sh05-macro-public-function-hashes)
       (:public-function-hashes identities)))]
  (when-not
   (and
    (= :uniform/stage2-compiler-artifact-plan (:kind raw-plan))
    (true? (:compiler-artifact-plan? raw-plan))
    (= 'uniform.macro (get-in raw-plan [:module :module]))
    (= :meta (get-in raw-plan [:module :profile]))
    (= :jvm (get-in raw-plan [:module :target]))
    (if development-current?
     (contains? #{#{} #{:memory/allocate}} (get-in raw-plan [:module :effects]))
     (= #{} (get-in raw-plan [:module :effects])))
    (= #{} (get-in raw-plan [:module :capabilities]))
    (= :safe (get-in raw-plan [:module :safety]))
    plan-shape-valid?
    (or development-current? historical-identities-valid?))
   (sh05-macro-boundary-fail!
    "C4-TRACE"
    request-source
    (if development-current?
      :current-macro-plan-and-functions
      :pinned-macro-plan-and-functions)
    identities
    {:source-mode source-mode}))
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
       (pr-str (c-backend-canonical-value authenticated-plan-base)))))
    binding-metadata
    (if development-current?
      {:artifact :uniform/sh05-development-macro-plan-binding,
       :revision-status :development-unadmitted,
       :source-authority :development-current}
      {:artifact :uniform/sh05-pinned-macro-plan-binding})]
   (when-not development-current?
    (reset!
     (input :sh05-macro-pinned-plan-identities)
     [plan identities]))
   (merge
    source
    identities
    binding-metadata
    {:status :complete,
     :semantic-authority :uniform-source,
     :compiled-by :clojure-stage0-seed,
     :executed-by :clojure-stage2-generic-rule-runner,
     :generic-bridge-residual? true,
     :self-hosted? false,
     :plan plan})))))

(defn
 current-plan-binding!
 ([request-source operations]
  (current-plan-binding! request-source operations :pinned))
 ([request-source operations source-mode]
  (let
   [input
   ^{:line 61, :column 54}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   sh05-macro-plan-identities
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-plan-identities)
   sh05-macro-build-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-build-binding!)
   sh05-macro-read-pinned-source!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-read-pinned-source!)]
   (when-not
    (contains? #{:pinned :development-current} source-mode)
    (sh05-macro-boundary-fail!
     "C4-TRACE"
     request-source
     :known-macro-source-mode
     source-mode
     {:allowed-source-modes [:pinned :development-current]}))
   (let
    [raw-context *macro-operation-context*
     context (when (valid-macro-operation-context? raw-context) raw-context)
     context-value (when context @context)
     expected-fingerprint (:operation-fingerprint context-value)
     fresh-before
     (sh05-macro-read-pinned-source! request-source source-mode)
     cached-source (:source context-value)
     cached-binding (:binding context-value)]
    (when (and raw-context (nil? context))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      request-source
      :current-macro-operation-context
      raw-context
      {:source-mode source-mode}))
    (when
     (and context
          (or
           (not= request-source (:source-path context-value))
           (not= source-mode (:source-mode context-value))))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      request-source
      :current-macro-operation-context
      {:source-path request-source,
       :source-mode source-mode}
      {:expected-source-path (:source-path context-value),
       :expected-source-mode (:source-mode context-value)}))
    (when
     (and context
          (not (same-operation-fingerprint?
                expected-fingerprint
                operations)))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      request-source
      :current-macro-operation-interposition
      (operation-fingerprint operations)
      {:source-mode source-mode}))
    (when
     (and cached-source
          (not= (source-identity cached-source)
                (source-identity fresh-before)))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      request-source
      (if (= :development-current source-mode)
       :current-macro-source-and-plan-binding
       :fresh-macro-source-and-plan-binding)
      fresh-before
      {:source-mode source-mode,
       :prepared-source (source-identity cached-source)}))
    (let
     [binding
      (or
       cached-binding
       (if (= :development-current source-mode)
        (sh05-macro-build-binding! request-source source-mode)
        @(input :sh05-macro-cached-binding)))
      fresh-after
      (if (and (= :development-current source-mode)
               (nil? cached-binding))
       (sh05-macro-read-pinned-source! request-source source-mode)
       fresh-before)
      source-snapshot-stable?
      (= (source-identity fresh-before) (source-identity fresh-after))
      identities
      (when (:plan binding)
       (sh05-macro-plan-identities (:plan binding)))
      plan-valid?
      (and
       (map? (:plan binding))
       (= :uniform/stage2-compiler-artifact-plan (get-in binding [:plan :kind]))
       (true? (get-in binding [:plan :compiler-artifact-plan?]))
       (= 'uniform.macro (get-in binding [:plan :module :module]))
       (= :meta (get-in binding [:plan :module :profile]))
       (= :jvm (get-in binding [:plan :module :target]))
       (if (= :development-current source-mode)
        (contains? #{#{} #{:memory/allocate}} (get-in binding [:plan :module :effects]))
        (= #{} (get-in binding [:plan :module :effects])))
       (= #{} (get-in binding [:plan :module :capabilities]))
       (= :safe (get-in binding [:plan :module :safety])))
      binding-identities
      (select-keys
       binding
       [:plan-semantic-hash
        :functions-semantic-hash
        :function-count
        :function-names-hash
        :function-shapes-hash
        :public-function-hashes
        :public-function-shapes])
      source-valid?
      (= (source-identity fresh-after) (source-identity binding))
      metadata-valid?
      (or
       (= :pinned source-mode)
       (and
        (= :development-unadmitted (:revision-status binding))
        (= :development-current (:source-authority binding))))
      identities-valid?
      (and
       plan-valid?
       (map? identities)
       (every? #(contains? binding %)
               [:plan-semantic-hash
                :functions-semantic-hash
                :function-count
                :function-names-hash
                :function-shapes-hash
                :public-function-hashes
                :public-function-shapes])
       (= binding-identities identities))]
     (when-not
      (and
       source-valid?
       metadata-valid?
       identities-valid?
       source-snapshot-stable?)
      (sh05-macro-boundary-fail!
       "C4-TRACE"
       request-source
       (if (= :development-current source-mode)
        :current-macro-source-and-plan-binding
        :fresh-macro-source-and-plan-binding)
       binding
       {:source-mode source-mode,
        :source-valid? source-valid?,
        :metadata-valid? metadata-valid?,
        :plan-valid? plan-valid?,
        :identities-valid? identities-valid?,
        :source-snapshot-stable? source-snapshot-stable?}))
     (when context
      (swap! context assoc :source fresh-after :binding binding))
     binding)))))

(defn
 execute-plan!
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
   sh05-macro-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-boundary-fail!)]
  (try
   ((owner-function sh04-syntax-strip-host-metadata)
    ((owner-function p15-s23-stage2-runtime-execute-function)
     {:engine :uniform-sh05-pinned-macro-runner,
      :compiler-artifact-plan? true}
     (:plan binding)
     function
     ((owner-function sh04-syntax-strip-host-metadata) arguments)))
   (catch
    InterruptedException
    interrupted
    (.interrupt (Thread/currentThread))
    (throw interrupted))
   (catch
    StackOverflowError
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-DEPTH"
     source-path
     :bounded-macro-host-stack
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    AssertionError
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-RETURN"
     source-path
     :contained-macro-assertion
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    LinkageError
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-RETURN"
     source-path
     :contained-macro-linkage
     function
     {:contained-host-error (.getName (class error))}))
   (catch
    clojure.lang.ExceptionInfo
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-RETURN"
     source-path
     :contained-macro-runtime-diagnostic
     function
     {:contained-diagnostic (:id (ex-data error))}))
   (catch
    Exception
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-RETURN"
     source-path
     :contained-macro-host-failure
     function
     {:contained-host-error (.getName (class error)),
      :cause-message (.getMessage error)})))))

(defn
 resolve-digest-preimage!
 [source-path request resolved-digests operations]
 (let
  [sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   ordinal
   (:ordinal request)
   purpose
   (:purpose request)
   preimage
   (:preimage request)]
  (case
   purpose
   :sh05-expanded-syntax-id
   (do
    (when-not
     (and (= 0 ordinal) (empty? resolved-digests))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      source-path
      :exact-expanded-syntax-request
      request
      {:resolved-digest-count (count resolved-digests)}))
    preimage)
   :sh05-expansion-provenance-binding-id
   (do
    (when-not
     (and
      (= 1 ordinal)
      (= 1 (count resolved-digests))
      (= {:digest-ref 0} (:semantic-artifact-id preimage)))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      source-path
      :declared-provenance-artifact-reference
      (:semantic-artifact-id preimage)
      {:resolved-digest-count (count resolved-digests)}))
    (assoc preimage :semantic-artifact-id (first resolved-digests)))
   :sh05-macro-diagnostic-id
   (do
    (when-not
     (and (= 0 ordinal) (empty? resolved-digests))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      source-path
      :exact-macro-diagnostic-request
      request
      {:resolved-digest-count (count resolved-digests)}))
    preimage)
   (sh05-macro-boundary-fail!
    "C4-TRACE"
    source-path
    :known-macro-digest-request-purpose
    purpose
    {:ordinal ordinal}))))

(defn
 resolve-digests!
 [source-path digest-requests operations]
 (let
  [p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   sh05-resolve-request-preimage!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-resolve-request-preimage!)]
  (reduce
   (fn
    [resolved request]
    (let
     [ordinal
      (:ordinal request)
      preimage
      (sh05-resolve-request-preimage! source-path request resolved)]
     (when-not
      (= ordinal (count resolved))
      (sh05-macro-boundary-fail!
       "C4-TRACE"
       source-path
       :ordered-macro-digest-requests
       request
       {:resolved-count (count resolved)}))
     (conj
      resolved
      (p15-s23-c6c10-canonical-digest source-path preimage))))
   []
   digest-requests)))

(defn
 raise-rejection!
 [source-path raw resolved-digests operations]
 (let
  [c4-macro-fail!
   (.valAt ^clojure.lang.ILookup operations :c4-macro-fail!)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   source-span
   (.valAt ^clojure.lang.ILookup operations :source-span)
   diagnostic
   (let
    [template (first (:diagnostics raw))]
    (when-not
     (and
      (= 1 (count resolved-digests))
      (= {:digest-ref 0} (:diagnostic-id-request template)))
     ((owner-function sh05-macro-boundary-fail!)
      "C4-TRACE"
      source-path
      :declared-diagnostic-id-reference
      (:diagnostic-id-request template)
      {:resolved-digest-count (count resolved-digests)}))
    (assoc template :diagnostic-id-request (first resolved-digests)))
   rule
   (:rule diagnostic)]
  ((owner-function c4-macro-fail!)
   rule
   source-path
   {:source-span ((owner-function source-span) source-path 0),
    :macro (:macro-name diagnostic),
    :macro-version (:macro-version diagnostic),
    :profile (:profile diagnostic),
    :target (:target diagnostic),
    :build-effects (:build-effects diagnostic),
    :capabilities (:capabilities diagnostic),
    :hygiene (:hygiene-context diagnostic)}
   {:severity (:severity diagnostic),
    :diagnostic-family :c4-macro-expansion,
    :stage :macro-expansion,
    :facts (:facts diagnostic),
    :remediation (:remediation diagnostic),
    :uniform-diagnostic diagnostic,
    :diagnostic-id (get diagnostic :diagnostic-id-request)})))

(defn
 contain-operation!
 [source-path responsibility operation operations]
 (let
  [input
   ^{:line 61, :column 54}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh05-macro-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-boundary-fail!)]
  (try
   (operation)
   (catch
    InterruptedException
    interrupted
    (.interrupt (Thread/currentThread))
    (throw interrupted))
   (catch
    StackOverflowError
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-DEPTH"
     source-path
     responsibility
     nil
     {:contained-host-error (.getName (class error))}))
   (catch
    clojure.lang.ExceptionInfo
    error
    (if
     (contains?
      (set (input :c4-macro-diagnostic-ids))
      (:id (ex-data error)))
     (throw error)
     ((owner-function sh05-macro-boundary-fail!)
      "C4-TRACE"
      source-path
      responsibility
      nil
      {:contained-diagnostic (:id (ex-data error))})))
   (catch
    Throwable
    error
    ((owner-function sh05-macro-boundary-fail!)
     "C4-RETURN"
     source-path
     responsibility
     nil
     {:contained-host-error (.getName (class error)),
      :cause-message (.getMessage error)})))))

(defn
 resolve-expansion-template!
 [source-path expansion-template resolved-digests operations]
 (let
  [sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   output-reference
   {:digest-ref 0}
   provenance-reference
   {:digest-ref 1}
   output-reference-slots
   [[:artifact-id]
    [:output-syntax-id]
    [:macro-expansion-trace 0 :output-syntax-ids 0]
    [:metadata-ledger 0 :output-syntax-id]
    [:generated-origin-source-map 0 :output-syntax-id]]]
  (when-not
   (and
    (= 2 (count resolved-digests))
    (every?
     (fn*
      [p1__45134#]
      (= output-reference (get-in expansion-template p1__45134#)))
     output-reference-slots)
    (=
     provenance-reference
     (:provenance-binding-id expansion-template)))
   (sh05-macro-boundary-fail!
    "C4-TRACE"
    source-path
    :declared-macro-output-reference-slots
    {:output-references
     (mapv
      (fn* [p1__45135#] (get-in expansion-template p1__45135#))
      output-reference-slots),
     :provenance-reference (:provenance-binding-id expansion-template)}
    {:resolved-digest-count (count resolved-digests)}))
  (->
   (reduce
    (fn
     [template slot]
     (assoc-in template slot (first resolved-digests)))
    expansion-template
    output-reference-slots)
   (assoc :provenance-binding-id (second resolved-digests)))))

(defn
 expand
 [source-path binding request operations]
 (let
  [sh05-contain-coordinator-operation!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-contain-coordinator-operation!)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   sh05-macro-execute!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-execute!)
   sh05-macro-raise-rejection!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-raise-rejection!)
   sh05-macro-resolve-digests!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-resolve-digests!)
   sh05-resolve-expansion-template!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-resolve-expansion-template!)
   raw
   (sh05-macro-execute!
    source-path
    binding
    'sh05-expand-macro-template
    [request])
   digest-requests
   (:digest-requests raw)
   resolved-digests
   (sh05-contain-coordinator-operation!
    source-path
    :bounded-ordered-macro-digest-resolution
    (fn*
     []
     (sh05-macro-resolve-digests! source-path digest-requests)))]
  (if
   (= :rejected (:status raw))
   (sh05-contain-coordinator-operation!
    source-path
    :structured-macro-rejection-packaging
    (fn*
     []
     (sh05-macro-raise-rejection! source-path raw resolved-digests)))
   (let
    [template-verification
     (sh05-macro-execute!
      source-path
      binding
      'sh05-verify-macro-template
      [(:expansion-template raw) digest-requests])
     resolved-expansion
     (sh05-contain-coordinator-operation!
      source-path
      :bounded-macro-reference-resolution
      (fn*
       []
       (sh05-resolve-expansion-template!
        source-path
        (:expansion-template raw)
        resolved-digests)))
     resolved-verification
     (sh05-macro-execute!
      source-path
      binding
      'sh05-verify-macro-resolved
      [resolved-expansion digest-requests resolved-digests])]
    (when-not
     (and
      (= :passed (:status template-verification))
      (= :passed (:status resolved-verification)))
     (sh05-macro-boundary-fail!
      "C4-TRACE"
      source-path
      :fresh-uniform-macro-verification
      {:template template-verification,
       :resolved resolved-verification}
      {}))
    {:raw-template-result
     (select-keys
      raw
      [:artifact :schema-version :status :expansion-template]),
     :digest-requests digest-requests,
     :resolved-digests resolved-digests,
     :resolved-expansion resolved-expansion,
     :template-verification
     (select-keys
      template-verification
      [:artifact :schema-version :status :rule]),
     :resolved-verification
     (select-keys
      resolved-verification
      [:artifact :schema-version :status :rule])}))))

(defn
 merge-request
 [left right operations]
 (let
  [sh05-deep-merge
   (.valAt ^clojure.lang.ILookup operations :sh05-deep-merge)]
  (merge-with
   (fn
    [left-value right-value]
    (if
     (and (map? left-value) (map? right-value))
     (sh05-deep-merge left-value right-value)
     right-value))
   left
   right)))

(defn defn-form? [form] (and (seq? form) (= 'defn (first form))))

(defn
 defmacro-form?
 [form]
 (and (seq? form) (= 'defmacro (first form))))

(defn
 semantic-component-id
 [call-site-syntax-id role value operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh04-syntax-strip-host-metadata
   (.valAt
    ^clojure.lang.ILookup operations
    :sh04-syntax-strip-host-metadata)]
  (reader-canonical-hash
   {:domain :uniform/sh05-input-syntax-component-v1,
    :call-site-syntax-id call-site-syntax-id,
    :role role,
    :semantic-value (sh04-syntax-strip-host-metadata value)})))

(defn
 request
 ([source-path c3-artifact module syntax form operations]
  (request source-path c3-artifact module syntax form operations nil))
 ([source-path c3-artifact module syntax form operations request-context]
  (let
   [input
   ^{:line 78, :column 42}
   (.valAt ^clojure.lang.ILookup operations :input)
   reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh05-semantic-component-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-semantic-component-id)
   macro-version
   (or (:macro-version request-context)
       (input :sh05-macro-version))
   source-byte-count
   (or (:source-byte-count request-context)
       (input :sh05-macro-expected-source-byte-count))
   [_ name parameters & body]
   form
   call-site-syntax-id
   (:syntax/id syntax)
   reader-binding
   (get-in
    c3-artifact
    [:uniform-syntax-boundary :reader-semantic-binding])
   reader-source-revision
   (get-in
    c3-artifact
    [:uniform-syntax-boundary :reader-source-revision])
   invariant-hashes
   (cached-invariant-request-hashes
    reader-canonical-hash
    macro-version
    (:profile module))
   macro-environment-id
   (:macro-environment-id invariant-hashes)
   base-policy
   (:base-policy invariant-hashes)
   build-policy-id
   (:build-policy-id invariant-hashes)
   definition-syntax-id
   (:definition-syntax-id invariant-hashes)
   trace-replay-id
   (reader-canonical-hash
    {:domain :uniform/sh05-trace-replay-v1,
     :call-site-syntax-id call-site-syntax-id,
     :macro-environment-id macro-environment-id,
     :build-policy-id build-policy-id})
   semantic-span
   (let
    [span
     (select-keys
      (:span syntax)
      [:file
       :byte-start
       :byte-end
       :scalar-start
       :scalar-end
       :line-start
       :column-start
       :line-end
       :column-end])]
    (assoc span :source (:file span)))]
  {:call
   {:hygiene (select-keys (:hygiene syntax) [:marks :lexical-scopes]),
    :macro-version macro-version,
    :call-site-syntax-id call-site-syntax-id,
    :origin-chain (vec (:origin syntax)),
    :name-syntax-id
    (sh05-semantic-component-id call-site-syntax-id :name name),
    :definition-span
    {:source (input :sh05-macro-source-relative-path),
     :byte-start 0,
     :byte-end source-byte-count},
    :semantic-call-span semantic-span,
    :body-syntax-ids
    (mapv
     (fn*
      [p1__174# p2__175#]
      (sh05-semantic-component-id
       call-site-syntax-id
       [:body p1__174#]
       p2__175#))
     (range)
     body),
    :parameter-vector-syntax-id
    (sh05-semantic-component-id
     call-site-syntax-id
     :parameters
     parameters),
    :call-site-span (:span syntax),
    :macro-name 'defn,
    :definition-syntax-id definition-syntax-id,
    :metadata (or (:metadata syntax) {})},
   :reader-source-revision reader-source-revision,
   :schema-version 1,
   :reader-binding reader-binding,
   :policy
   (assoc base-policy :recorded-trace-replay-id trace-replay-id),
   :source-revision-id (:revision-id reader-source-revision),
   :context
   {:phase :macro-expansion,
    :profile (:profile module),
    :target (:target module),
    :macro-environment-id macro-environment-id,
    :build-policy-id build-policy-id,
    :trace-replay-id trace-replay-id},
   :provenance {:actual-source-path source-path},
   :reader-semantic-binding-id (:semantic-binding-id reader-binding),
   :artifact :uniform/sh05-authenticated-c3-macro-request})))

(defn
 source-syntax-stream
 [c3-artifact]
 (filterv
  (fn*
   [p1__176#]
   (not= :generated-form (get-in p1__176# [:form :kind])))
  (:syntax-object-stream c3-artifact)))

(defn- strip-host-meta
  [value]
  (let [clean
        (cond
          (map? value)
          (reduce-kv
           (fn [acc k v]
             (assoc acc (strip-host-meta k) (strip-host-meta v)))
           (empty value)
           value)
          (vector? value) (mapv strip-host-meta value)
          (set? value) (into (empty value) (map strip-host-meta) value)
          (seq? value) (apply list (map strip-host-meta value))
          :else value)]
    (if (instance? clojure.lang.IObj clean) (with-meta clean nil) clean)))

(defn
 expanded-form
 [form operations]
 (let
  [sh05-defn-form?
   (.valAt ^clojure.lang.ILookup operations :sh05-defn-form?)]
  (if
   (sh05-defn-form? form)
   (let
    [[_ name parameters & body] form]
    (list 'def name (apply list 'fn parameters body)))
   form)))

(defn
 trace-record
 [run profile target]
 (let
  [expansion
   (:resolved-expansion run)
   trace
   (first (:macro-expansion-trace expansion))
   origin
   (get-in expansion [:generated-origin-source-map 0 :origin])]
  {:capabilities (:capabilities trace),
   :hygiene (:hygiene trace),
   :macro-version (:macro-version trace),
   :diagnostics [],
   :build-effects (:build-effects trace),
   :definition-span (:definition-span trace),
   :macro 'defn,
   :call-site-span (:call-site-span trace),
   :artifact :uniform/macro-expansion-step,
   :target target,
   :trace-replay-id (:trace-replay-id trace),
   :step (:step trace),
   :input-syntax-id (first (:input-syntax-ids trace)),
   :profile profile,
   :generated-origin [origin],
   :output-syntax-id (first (:output-syntax-ids trace))}))

(defn
 expanded-syntax-object
 [syntax form run operations]
 (let
  [sh05-expanded-form
   (.valAt ^clojure.lang.ILookup operations :sh05-expanded-form)]
  (if
   run
   (let
    [expansion
     (:resolved-expansion run)
     output-id
     (:output-syntax-id expansion)
     origin
     (get-in expansion [:generated-origin-source-map 0 :origin])]
    (->
     syntax
     (assoc
      :artifact
      :uniform/expanded-syntax-object
      :form
      (strip-host-meta (sh05-expanded-form form))
      :syntax/id
      output-id
      :expanded-syntax-id
      output-id
      :phase
      :macro-expanded)
     (update :origin (fn* [p1__177#] (conj (vec p1__177#) origin)))))
   (assoc
    syntax
    :artifact
    :uniform/expanded-syntax-object
    :form
    (strip-host-meta form)
    :expanded-syntax-id
    (:syntax/id syntax)
    :phase
    :macro-expanded))))

(defn
 expanded-graph
 [expanded-stream trace]
 (let
  [nodes
   (mapv
    (fn
     [syntax]
     {:id (:expanded-syntax-id syntax),
      :kind :expanded-syntax,
      :form (:form syntax)})
    expanded-stream)
   node-ids
   (set (map :id nodes))
   edges
   (mapv
    (fn
     [step]
     {:from (:input-syntax-id step), :to (:output-syntax-id step)})
    trace)]
  {:artifact :uniform/sh05-expanded-syntax-graph,
   :nodes nodes,
   :edges edges,
   :node-ids node-ids,
   :status :complete}))

(defn
 expanded-graph-valid?
 [graph]
 (let
  [node-ids (set (map :id (:nodes graph)))]
  (and
   (= node-ids (:node-ids graph))
   (every?
    (fn
     [edge]
     (and
      (contains? node-ids (:to edge))
      (or (contains? node-ids (:from edge)) (string? (:from edge)))))
    (:edges graph)))))

(defn
 envelope-descriptor
 [source-path binding summary operations]
 (let
  [input
   ^{:line 78, :column 42}
   (.valAt ^clojure.lang.ILookup operations :input)
   p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   projection-name
   :macro-product-identities
   fact-name
   :macro-product-binding
   identity-name
   :macro-result
   identity-domain
   :uniform/sh05-macro-result-identity-v2
   evidence-id
   (p15-s23-c6c10-canonical-digest
    source-path
    {:domain :uniform/sh05-macro-envelope-evidence-v2,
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
   artifact-id
   (p15-s23-c6c10-canonical-digest
    source-path
    {:macro-result (:artifact-id summary)})]
  {:proof-composite
   {:proof-records [{:proof-id evidence-id, :status :checked}],
    :proof-certificate-table {evidence-id {:status :checked}},
    :proof-summary {:required 1, :checked 1},
    :proof-usage [{:proof-id evidence-id, :used-by :macro-products}]},
   :effect-capability-relation
   {:effect-facts {:declared #{}, :observed #{}},
    :capability-facts {:required #{}, :granted #{}},
    :capability-proof-facts {:proof-ids [evidence-id]},
    :effect-order [],
    :provider-selections [],
    :grant-scopes []},
   :semantic-projections
   [{:name projection-name,
     :role :complete-macro-product-identities,
     :entry-count (count summary),
     :value summary}],
   :stage (input :sh05-macro-envelope-stage),
   :lineage
   [{:stage :sh05-macro,
     :artifact-kind :uniform/sh05-macro-expansion-artifact,
     :semantic-id (:artifact-id summary),
     :artifact-id artifact-id,
     :verification-id evidence-id,
     :relation :produced-from-uniform-macro}],
   :identity-subjects
   [{:name identity-name,
     :domain identity-domain,
     :preimage identity-preimage,
     :observed-id observed-id}],
   :projection-contract
   {:contract-kind :uniform/sh05-macro-product-envelope-contract,
    :contract-version 1,
    :profile :meta,
    :target :jvm,
    :required-semantic-projections [projection-name],
    :required-fact-families [fact-name],
    :required-identity-subjects [identity-name]},
   :schema-version 2,
   :source-revision
   {:source-content-hash (:source-content-hash binding),
    :builder-function 'sh05-expand-macro-template,
    :builder-semantic-hash
    (get
     (:public-function-hashes binding)
     'sh05-expand-macro-template),
    :source-byte-count (:source-byte-count binding),
    :functions-semantic-hash (:functions-semantic-hash binding),
    :source-language :uniform,
    :function-shapes (input :sh05-macro-public-function-shapes),
    :owner :sh05-macro,
    :logical-source-path (input :sh05-macro-source-relative-path),
    :plan-semantic-hash (:plan-semantic-hash binding)},
   :actual-path-provenance
   {:source-path source-path,
    :workspace-root (System/getProperty "user.dir"),
    :invocation-root (System/getProperty "user.dir")},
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
   {:root-id "sh05-macro-result",
    :node-ids ["sh05-macro-result"],
    :proof-reference-ids [evidence-id],
    :observed-maximum-depth 0,
    :observed-node-count 1,
    :observed-edge-count 0,
    :runtime-check-reference-ids [],
    :fact-reference-ids [evidence-id],
    :edges [],
    :origin-reference-ids []},
   :artifact :uniform/private-authenticated-envelope-descriptor,
   :artifact-kind (input :sh05-macro-sealed-artifact-kind)}))

(defn
 path-neutral-value
 [value operations]
 (let
  [sh05-path-neutral-semantic-value
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-path-neutral-semantic-value)]
  (cond
   (map? value)
   (let
    [clean
     (into
      {}
      (keep
       (fn
        [[key item]]
        (when-not
         (contains?
          #{:workspace-root :invocation-root :actual-source-path}
          key)
         [key (sh05-path-neutral-semantic-value item)])))
      value)]
    (if
     (and
      (contains? clean :byte-start)
      (or (contains? clean :source) (contains? clean :file)))
     (let
      [semantic-source (or (:file clean) (:source clean))]
      (cond->
       clean
       (contains? clean :source)
       (assoc :source semantic-source)
       (contains? clean :file)
       (assoc :file semantic-source)))
     clean))
   (vector? value)
   (mapv sh05-path-neutral-semantic-value value)
   (set? value)
   (into #{} (map sh05-path-neutral-semantic-value) value)
   (seq? value)
   (apply list (map sh05-path-neutral-semantic-value value))
   :else
   value)))

(defn
 identity-chunks
 [values projector operations]
 (let
  [input
   ^{:line 78, :column 42}
   (.valAt ^clojure.lang.ILookup operations :input)]
  (->>
   values
   (map-indexed vector)
   (partition-all (input :sh05-identity-chunk-width))
   (map-indexed
    (fn
     [chunk-index entries]
     {:chunk-index chunk-index,
      :start-ordinal (first (first entries)),
      :item-count (count entries),
      :items
      (mapv
       (fn [[ordinal value]] (projector ordinal value))
       entries)}))
   vec)))

(defn
 run-summary
 [run]
 (let
  [raw
   (:raw-template-result run)
   resolved
   (:resolved-expansion run)
   trace
   (first (:macro-expansion-trace resolved))]
  {:raw-result
   {:artifact (:artifact raw),
    :schema-version (:schema-version raw),
    :status (:status raw)},
   :digest-contract
   (mapv
    (fn* [p1__178#] (select-keys p1__178# [:ordinal :purpose]))
    (:digest-requests run)),
   :semantic-resolved-digest (first (:resolved-digests run)),
   :resolved-expansion
   (select-keys
    resolved
    [:artifact
     :schema-version
     :artifact-id
     :status
     :macro
     :macro-version
     :input-syntax-id
     :output-syntax-id
     :semantic-binding
     :profile
     :target
     :phase]),
   :trace-replay-id (:trace-replay-id trace),
   :template-verification (:template-verification run),
   :resolved-verification (:resolved-verification run)}))

(defn
 artifact-payload
 [artifact operations]
 (let
  [sh05-macro-run-semantic-summary
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-run-semantic-summary)
   sh05-ordered-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-ordered-identity-chunks)
   sh05-path-neutral-semantic-value
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-path-neutral-semantic-value)
   boundary
   (:uniform-macro-boundary artifact)]
  (sh05-path-neutral-semantic-value
   {:plan-binding
    (select-keys
     (:plan-binding boundary)
     [:artifact
      :status
      :semantic-authority
      :compiled-by
      :executed-by
      :generic-bridge-residual?
      :self-hosted?
      :source-language
      :source-byte-count
      :source-content-hash
      :source-mode
      :revision-status
      :source-authority
      :plan-semantic-hash
      :functions-semantic-hash
      :function-count
      :function-names-hash
      :function-shapes-hash
      :public-function-hashes
      :public-function-shapes]),
    :expanded-defn-count (:expanded-defn-count artifact),
    :macro-expansion-trace-id (:macro-expansion-trace-id artifact),
    :diagnostics (:diagnostics artifact),
    :expanded-syntax-stream-id (:expanded-syntax-stream-id artifact),
    :task (:task artifact),
    :expansion-run-count (count (:expansion-runs boundary)),
    :boundary-contract
    (select-keys
     boundary
     [:slice
      :owner
      :adapter-contract
      :target-source-reread?
      :clojure-adapter-residual?
      :self-hosted?]),
    :document-set (:document-set artifact),
    :governing-document (:governing-document artifact),
    :execution-boundary (:execution-boundary artifact),
    :macro-environment (:macro-environment artifact),
    :status (:status artifact),
    :slice (:slice artifact),
    :kind (:kind artifact),
    :expansion-run-chunks
    (sh05-ordered-identity-chunks
     (:expansion-runs boundary)
     (fn
      [ordinal run]
      {:ordinal ordinal,
       :summary (sh05-macro-run-semantic-summary run)})),
    :sh04-syntax-artifact (:sh04-syntax-artifact artifact),
    :pass (:pass artifact),
    :domain :uniform/sh05-macro-source-artifact-v2})))

(defn
 artifact-identity-input
 [artifact operations]
 (let
  [sh05-macro-artifact-semantic-payload
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-artifact-semantic-payload)]
  (sh05-macro-artifact-semantic-payload artifact)))

(defn
 artifact-id
 [artifact operations]
 (let
  [p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   sh05-macro-artifact-identity-input
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-artifact-identity-input)]
  (p15-s23-c6c10-canonical-digest
   "<sh05-macro-artifact>"
   (sh05-macro-artifact-identity-input artifact))))

(defn
 stream-identity-input
 [expanded-stream operations]
 (let
  [sh05-ordered-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-ordered-identity-chunks)]
  {:domain :uniform/sh05-expanded-syntax-stream-v2,
   :item-count (count expanded-stream),
   :item-chunks
   (sh05-ordered-identity-chunks
    expanded-stream
    (fn
     [ordinal syntax]
     {:ordinal ordinal,
      :expanded-syntax-id (:expanded-syntax-id syntax)}))}))

(defn
 stream-id
 [source-path expanded-stream operations]
 (let
  [p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   sh05-expanded-syntax-stream-identity-input
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-expanded-syntax-stream-identity-input)]
  (p15-s23-c6c10-canonical-digest
   source-path
   (sh05-expanded-syntax-stream-identity-input expanded-stream))))

(defn
 trace-identity-input
 [trace operations]
 (let
  [sh05-ordered-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-ordered-identity-chunks)]
  {:domain :uniform/sh05-macro-expansion-trace-v2,
   :item-count (count trace),
   :item-chunks
   (sh05-ordered-identity-chunks
    trace
    (fn
     [ordinal step]
     {:ordinal ordinal,
      :input-syntax-id (:input-syntax-id step),
      :output-syntax-id (:output-syntax-id step),
      :macro (:macro step),
      :macro-version (:macro-version step),
      :trace-replay-id (:trace-replay-id step)}))}))

(defn
 trace-id
 [source-path trace operations]
 (let
  [p15-s23-c6c10-canonical-digest
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-c6c10-canonical-digest)
   sh05-macro-trace-identity-input
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-trace-identity-input)]
  (p15-s23-c6c10-canonical-digest
   source-path
   (sh05-macro-trace-identity-input trace))))

(defn
 envelope-summary
 [artifact operations]
 (let
  [sh05-ordered-identity-chunks
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-ordered-identity-chunks)]
  {:expanded-defn-count (:expanded-defn-count artifact),
   :macro-expansion-trace-id (:macro-expansion-trace-id artifact),
   :expanded-syntax-stream-id (:expanded-syntax-stream-id artifact),
   :ordered-run-identity-chunks
   (sh05-ordered-identity-chunks
    (get-in artifact [:uniform-macro-boundary :expansion-runs])
    (fn
     [ordinal run]
     {:ordinal ordinal,
      :artifact-id (get-in run [:resolved-expansion :artifact-id]),
      :input-syntax-id
      (get-in run [:resolved-expansion :input-syntax-id]),
      :output-syntax-id
      (get-in run [:resolved-expansion :output-syntax-id]),
      :macro-version (get-in run [:resolved-expansion :macro-version]),
      :trace-replay-id
      (get-in
       run
       [:resolved-expansion
        :macro-expansion-trace
        0
        :trace-replay-id])})),
   :artifact-id (:artifact-id artifact),
   :sh04-artifact-id
   (get-in artifact [:sh04-syntax-artifact :artifact-id]),
   :status (:status artifact),
   :slice :SH-05,
   :ordered-run-count
   (count (get-in artifact [:uniform-macro-boundary :expansion-runs])),
   :semantic-payload-id (:artifact-id artifact)}))

(defn
 replay-report
 ([source-path boundary operations]
  (replay-report source-path boundary nil :pinned operations))
 ([source-path boundary invocation operations]
  (replay-report source-path boundary invocation :pinned operations))
 ([source-path boundary invocation source-mode operations]
  (with-macro-operation
   source-path
   source-mode
   operations
   (fn
    []
    (let
     [sh05-macro-current-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-current-binding!)
   sh05-macro-execute!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-execute!)
   binding
   (sh05-macro-current-binding! source-path invocation source-mode)
   reports
   (mapv
    (fn
     [run]
     (let
      [raw
       (:raw-template-result run)
       resolved
       (:resolved-expansion run)
       requests
       (:digest-requests run)
       digests
       (:resolved-digests run)]
      {:template
       (sh05-macro-execute!
        source-path
        binding
        'sh05-verify-macro-template
        [(:expansion-template raw) requests]),
       :resolved
       (sh05-macro-execute!
        source-path
        binding
        'sh05-verify-macro-resolved
        [resolved requests digests])}))
    (:expansion-runs boundary))
   template-passed?
   (every?
    (fn* [p1__179#] (= :passed (get-in p1__179# [:template :status])))
    reports)
   resolved-passed?
   (every?
    (fn* [p1__180#] (= :passed (get-in p1__180# [:resolved :status])))
    reports)]
     {:template
      {:status (if template-passed? :passed :failed),
       :verified-run-count (count reports)},
      :resolved
      {:status (if resolved-passed? :passed :failed),
       :verified-run-count (count reports)},
      :runs reports})))))

(defn
 source-snapshot!
 [source-path c2-artifact phase legacy? operations]
 (let
  [sh05-macro-boundary-fail!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-boundary-fail!)]
  (if
   legacy?
   {:canonical-path source-path,
    :byte-count nil,
    :bytes-hash (get-in c2-artifact [:source-unit-record :bytes-hash])}
   (let
    [source-unit
     (:source-unit-record c2-artifact)
     expected-path
     (:path source-unit)
     expected-hash
     (:bytes-hash source-unit)
     expected-count
     (or
      (:byte-count source-unit)
      (get-in
       c2-artifact
       [:uniform-reader-boundary
        :authenticated-envelope-descriptor
        :source-revision
        :source-byte-count]))
     snapshot
     (try
      (c2-pass-cache/bounded-source-snapshot! source-path)
      (catch
       Exception
       error
       (sh05-macro-boundary-fail!
        "C4-RETURN"
        source-path
        phase
        {:source-path source-path,
         :error-class (some-> error class .getName),
         :error-data (ex-data error)}
        {:required [:bounded-no-follow-source-snapshot]})))]
    (when-not
     (and
      (= source-path expected-path)
      (=
       (:canonical-path snapshot)
       (.getCanonicalPath (java.io.File. expected-path)))
      (= expected-hash (:bytes-hash snapshot))
      (or
       (nil? expected-count)
       (= (long expected-count) (long (:byte-count snapshot)))))
     (sh05-macro-boundary-fail!
      "C4-RETURN"
      source-path
      phase
      {:source-path source-path,
       :expected-path expected-path,
       :observed-canonical-path (:canonical-path snapshot),
       :expected-bytes-hash expected-hash,
       :observed-bytes-hash (:bytes-hash snapshot),
       :expected-byte-count expected-count,
       :observed-byte-count (:byte-count snapshot)}
      {:required
       [:source-path-provenance
        :source-bytes-hash
        :source-byte-count]}))
    snapshot))))

(defn
 source-stable!
 [source-path before c2-artifact legacy? operations]
 (let
  [sh05-authenticated-source-snapshot!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-authenticated-source-snapshot!)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   after
   (sh05-authenticated-source-snapshot!
    source-path
    c2-artifact
    :source-stability-after-c4
    legacy?)]
  (if
   legacy?
   after
   (do
    (when-not
     (=
      (select-keys before [:canonical-path :byte-count :bytes-hash])
      (select-keys after [:canonical-path :byte-count :bytes-hash]))
     (sh05-macro-boundary-fail!
      "C4-RETURN"
      source-path
      :source-mutated-during-c4
      {:before
       (select-keys before [:canonical-path :byte-count :bytes-hash]),
       :after
       (select-keys after [:canonical-path :byte-count :bytes-hash])}
      {:required [:stable-source-before-and-after-construction]}))
    after))))

(defn
 accept-syntax-parent!
 [source-path c3-artifact operations]
 (let
  [c3-artifact-id
   (.valAt ^clojure.lang.ILookup operations :c3-artifact-id)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   c2-artifact
   (:c2-reader-artifact c3-artifact)
   source-unit
   (:source-unit-record c2-artifact)
   report
   (:syntax-verification-report c3-artifact)
   proof
   (:capability-based-proof c3-artifact)
   results
   (:c3-syntax-results c3-artifact)
   observed-path
   (:path source-unit)
   artifact-id
   (try (c3-artifact-id c3-artifact) (catch Exception _ nil))
   passed?
   (and
    (map? c3-artifact)
    (= :uniform/stage0-c3-syntax-object-artifact (:kind c3-artifact))
    (= :passed (:status report))
    (= :complete (:status proof))
    (= :complete (:status results))
    (= (:artifact-id c3-artifact) artifact-id)
    (= source-path observed-path)
    (map? source-unit)
    (string? (:source-id source-unit))
    (string? (:bytes-hash source-unit))
    (=
     (:bytes-hash source-unit)
     (get-in source-unit [:identity-inputs :bytes-hash]))
    (=
     (:project-relative-path source-unit)
     (get-in source-unit [:identity-inputs :project-relative-path]))
    (=
     (:project-root source-unit)
     (get-in source-unit [:identity-inputs :project-root-id]))
    (=
     source-path
     (get-in
      c3-artifact
      [:uniform-syntax-boundary
       :authenticated-envelope-descriptor
       :actual-path-provenance
       :source-path]))
    (=
     source-path
     (get-in
      c3-artifact
      [:uniform-syntax-boundary
       :reader-authentication-provenance
       :actual-sh03-envelope-descriptor
       :actual-path-provenance
       :source-path]))
    (=
     :accepted
     (get-in
      c3-artifact
      [:uniform-syntax-boundary :authenticated-envelope :status]))
    (=
     :passed
     (get-in
      c3-artifact
      [:uniform-syntax-boundary
       :resolved-stream-verification
       :status])))]
  (when-not
   passed?
   (sh05-macro-boundary-fail!
    "C4-RETURN"
    source-path
    :authenticated-c3-syntax-parent
    {:source-path source-path,
     :observed-path observed-path,
     :artifact-kind (:kind c3-artifact),
     :artifact-id (:artifact-id c3-artifact),
     :recomputed-artifact-id artifact-id,
     :syntax-verification-status (:status report),
     :capability-proof-status (:status proof),
     :c3-results-status (:status results)}
    {:required
     [:complete-c3-artifact-identity
      :passed-c3-verifier
      :complete-c3-capability-proof
      :source-unit-path-provenance]}))
  c3-artifact))

(defn
 assemble
 ([source-path c3-artifact legacy? invocation operations]
  (assemble source-path c3-artifact legacy? invocation operations :pinned))
 ([source-path c3-artifact legacy? invocation operations source-mode]
  (with-macro-operation
   source-path
   source-mode
   operations
   (fn
    []
    (let
     [input
   ^{:line 78, :column 42}
   (.valAt ^clojure.lang.ILookup operations :input)
   c3-syntax-validate!
   (.valAt ^clojure.lang.ILookup operations :c3-syntax-validate!)
   p15-s23-stage2-sh02-descriptor-envelope
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-sh02-descriptor-envelope)
   p15-s23-stage2-sh02-descriptor-envelope-verify!
   (.valAt
    ^clojure.lang.ILookup operations
    :p15-s23-stage2-sh02-descriptor-envelope-verify!)
   parse-module
   (.valAt ^clojure.lang.ILookup operations :parse-module)
   sh03-reader-authenticated-envelope-options
   (.valAt
    ^clojure.lang.ILookup operations
    :sh03-reader-authenticated-envelope-options)
   sh05-authenticated-c3-parent!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-authenticated-c3-parent!)
   sh05-authenticated-source-snapshot!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-authenticated-source-snapshot!)
   sh05-deep-merge
   (.valAt ^clojure.lang.ILookup operations :sh05-deep-merge)
   sh05-default-macro-request
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-default-macro-request)
   sh05-defn-form?
   (.valAt ^clojure.lang.ILookup operations :sh05-defn-form?)
   sh05-expanded-graph
   (.valAt ^clojure.lang.ILookup operations :sh05-expanded-graph)
   sh05-expanded-syntax-object
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-expanded-syntax-object)
   sh05-expanded-syntax-stream-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-expanded-syntax-stream-id)
   sh05-macro-artifact-id
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-artifact-id)
   sh05-macro-artifact-verification
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-artifact-verification)
   sh05-macro-boundary-fail!
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-boundary-fail!)
   sh05-macro-capability-based-proof-for-construction
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-capability-based-proof-for-construction)
   sh05-macro-current-binding!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-current-binding!)
   sh05-macro-envelope-summary
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-envelope-summary)
   sh05-macro-sh02-descriptor
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-sh02-descriptor)
   sh05-macro-trace-id
   (.valAt ^clojure.lang.ILookup operations :sh05-macro-trace-id)
   sh05-package-trace
   (.valAt ^clojure.lang.ILookup operations :sh05-package-trace)
   sh05-run-macro-request!
   (.valAt ^clojure.lang.ILookup operations :sh05-run-macro-request!)
   sh05-source-snapshot-stable!
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-source-snapshot-stable!)
   sh05-source-syntax-stream
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-source-syntax-stream)]
  (sh05-authenticated-c3-parent! source-path c3-artifact)
  (let
   [ae-options
    (when
     invocation
     (sh03-reader-authenticated-envelope-options
      source-path
      invocation))
    c2-artifact
    (:c2-reader-artifact c3-artifact)
    source-before
    (sh05-authenticated-source-snapshot!
     source-path
     c2-artifact
     :source-authentication-before-c4
     legacy?)
    _
    (c3-syntax-validate! source-path c3-artifact invocation)
    forms
    (:parsed-semantic-values c2-artifact)
    module
    (parse-module source-path forms)
    binding
    (sh05-macro-current-binding! source-path invocation source-mode)
    source-syntax
    (sh05-source-syntax-stream c3-artifact)
    _
    (when-not
     (= (count forms) (count source-syntax))
     (sh05-macro-boundary-fail!
      "C4-RETURN"
      source-path
      :complete-sh04-source-syntax-lockstep
      {:forms (count forms), :syntaxes (count source-syntax)}
      {}))
    compiler-metadata
    (get-in module [:metadata :compiler])
    request-overrides
    (if
     (and
      (map? compiler-metadata)
      (contains? compiler-metadata :sh05-request))
     (:sh05-request compiler-metadata)
     {})
    _
    (when-not
     (map? request-overrides)
     (sh05-macro-boundary-fail!
      "C4-RETURN"
      source-path
      :map-shaped-macro-request-overrides
      request-overrides
      {:observed-type (some-> request-overrides class .getName)}))
    pairs
    (mapv
     (fn
      [form syntax]
      (if
       (sh05-defn-form? form)
       (let
        [request
         (sh05-deep-merge
          (sh05-default-macro-request
           source-path
           c3-artifact
           module
           syntax
           form
           invocation
           binding)
          request-overrides)]
        {:form form,
         :syntax syntax,
         :run (sh05-run-macro-request! source-path binding request)})
       {:form form, :syntax syntax, :run nil}))
     forms
     source-syntax)
    runs
    (mapv :run (filter :run pairs))
    expanded-stream
    (mapv
     (fn
      [{:keys [syntax form run]}]
      (sh05-expanded-syntax-object syntax form run))
     pairs)
    expanded-forms
    (mapv :form (subvec expanded-stream 1))
    trace
    (mapv
     (fn*
      [p1__181#]
      (sh05-package-trace p1__181# (:profile module) (:target module)))
     runs)
    stream-id
    (sh05-expanded-syntax-stream-id source-path expanded-stream)
    trace-id
    (sh05-macro-trace-id source-path trace)
    graph
    (sh05-expanded-graph expanded-stream trace)
    sh04-view
    {:artifact :uniform/sh04-syntax-object-artifact,
     :artifact-id (:artifact-id c3-artifact),
     :status :accepted,
     :syntax-stream-id
     (get-in
      c3-artifact
      [:uniform-syntax-boundary :resolved-syntax-result :artifact-id])}
    plan-binding
    (dissoc binding :plan :source-text)
    boundary-base
    {:plan-binding plan-binding,
     :raw-template-result (:raw-template-result (first runs)),
     :clojure-adapter-residual? true,
     :resolved-expansion (:resolved-expansion (first runs)),
     :digest-requests (:digest-requests (first runs)),
     :resolved-digests (:resolved-digests (first runs)),
     :self-hosted? false,
     :expansion-runs runs,
     :slice :SH-05,
     :authenticated-sh04-artifact c3-artifact,
     :adapter-contract (input :sh05-macro-adapter-contract),
     :target-source-reread? false,
     :owner :uniform-source}
    artifact-base
    {:expanded-defn-count (count runs),
     :capability-based-proof nil,
     :macro-expansion-trace-id trace-id,
     :diagnostics [],
     :expanded-syntax-stream-id stream-id,
     :expanded-forms expanded-forms,
     :task "SH-05",
     :artifact-id nil,
     :expanded-syntax-stream expanded-stream,
     :expanded-syntax-graph graph,
     :document-set ["L4" "C4"],
     :governing-document (input :c4-macro-governing-document),
     :execution-boundary
     (merge
      {:macro-authority :uniform,
       :uniform-module 'uniform.macro,
       :plan-runner :clojure-stage0,
       :digest-resolver :clojure-stage0,
       :envelope-binder :clojure-stage0,
       :c4-stage0-adapter :compatibility-only,
       :self-hosted? false}
      (when (= :development-current source-mode)
       {:macro-source-mode :development-current,
        :macro-revision-status :development-unadmitted,
        :macro-source-authority :development-current})),
     :macro-environment
     {:artifact :uniform/sh05-macro-environment,
      :macros
      [{:name 'defn,
        :version (get-in binding [:public-function-hashes 'sh05-expand-macro-template]),
        :phase :macro-expansion}],
      :status :complete},
     :status :accepted,
     :slice :SH-05,
     :kind :uniform/sh05-macro-expansion-artifact,
     :generated-origin-source-map
     (mapv
      (fn*
       [p1__182#]
       (select-keys p1__182# [:output-syntax-id :generated-origin]))
      trace),
     :uniform-macro-boundary boundary-base,
     :provenance
     {:source-path source-path,
      :source-id
      (get-in c2-artifact [:source-unit-record :source-id])},
     :sh04-syntax-artifact sh04-view,
     :pass
     {:name :sh05-uniform-macro-expansion,
      :input :authenticated-sh04-syntax,
      :output :authenticated-sh05-expanded-syntax,
      :preserves
      [:syntax-identity :metadata :hygiene :origins :reader-lineage],
      :rejects (input :c4-macro-diagnostic-ids)},
     :macro-expansion-trace trace}
    artifact-id
    (sh05-macro-artifact-id artifact-base)
    summary
    (sh05-macro-envelope-summary
     (assoc artifact-base :artifact-id artifact-id))
    descriptor
    (sh05-macro-sh02-descriptor source-path binding summary)
    envelope
    (apply
     p15-s23-stage2-sh02-descriptor-envelope
     (cond->
      [(input :sh05-macro-envelope-stage)
       (input :sh05-macro-sealed-artifact-kind)
       descriptor
       source-path]
      ae-options
      (conj ae-options)))
    _
    (apply
     p15-s23-stage2-sh02-descriptor-envelope-verify!
     (cond->
      [envelope
       (input :sh05-macro-envelope-stage)
       (input :sh05-macro-sealed-artifact-kind)
       descriptor
       source-path]
      ae-options
      (conj ae-options)))
    artifact-with-envelope
    (->
     artifact-base
     (assoc :artifact-id artifact-id)
     (assoc-in
      [:uniform-macro-boundary :authenticated-envelope-descriptor]
      descriptor)
     (assoc-in
      [:uniform-macro-boundary :authenticated-envelope]
      envelope))
    captured-proof
    (atom nil)
    proof
    (clojure.core/binding
     [*captured-construction-proof-ok* captured-proof]
     (sh05-macro-capability-based-proof-for-construction
      artifact-with-envelope
      invocation
      source-mode))
    artifact
    (assoc artifact-with-envelope :capability-based-proof proof)
    final-report
    (let [captured @captured-proof]
      (if (and captured
               (identical? artifact-with-envelope (first captured))
               (identical? proof (second captured))
               (= :complete (:status proof))
               (empty? (:failed-checks proof))
               (= proof (:capability-based-proof artifact))
               (var? sh05-macro-artifact-verification))
        {:status :passed}
        (sh05-macro-artifact-verification artifact invocation source-mode)))]
   (when-not
    (= :passed (:status final-report))
    (sh05-macro-boundary-fail!
     "C4-TRACE"
     source-path
     :final-authenticated-macro-artifact
     (:failed-checks final-report)
     {}))
   (sh05-source-snapshot-stable!
    source-path
    source-before
    c2-artifact
    legacy?)
     artifact))))))

(defn
 c4-identity-input
 [artifact]
 {:build-effect-log (:build-effect-log artifact),
  :capability-based-proof (:capability-based-proof artifact),
  :macro-expansion-trace-id
  (get-in
   artifact
   [:sh05-macro-expansion-artifact :macro-expansion-trace-id]),
  :hygiene-capture-records (:hygiene-capture-records artifact),
  :diagnostics (:diagnostics artifact),
  :expanded-syntax-stream-id
  (get-in
   artifact
   [:sh05-macro-expansion-artifact :expanded-syntax-stream-id]),
  :task (:task artifact),
  :sh05-artifact-id
  (get-in artifact [:sh05-macro-expansion-artifact :artifact-id]),
  :document-set (:document-set artifact),
  :macro-safety-declarations (:macro-safety-declarations artifact),
  :governing-document (:governing-document artifact),
  :execution-boundary (:execution-boundary artifact),
  :macro-expansion-input (:macro-expansion-input artifact),
  :macro-environment (:macro-environment artifact),
  :kind (:kind artifact),
  :domain :uniform/sh05-c4-compatibility-artifact-v1})

(defn
 c4-artifact-id
 [artifact operations]
 (let
  [reader-canonical-hash
   (.valAt ^clojure.lang.ILookup operations :reader-canonical-hash)
   sh05-c4-compatibility-identity-input
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-c4-compatibility-identity-input)]
  (reader-canonical-hash
   (sh05-c4-compatibility-identity-input artifact))))

(defn
 c4-artifact
 [_source-path sh05 operations]
 (let
  [input
   ^{:line 78, :column 42}
   (.valAt ^clojure.lang.ILookup operations :input)
   sh05-c4-compatibility-artifact-id
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-c4-compatibility-artifact-id)
   artifact-base
   {:build-effect-log
    {:artifact :uniform/macro-build-effect-log,
     :records [],
     :status :complete},
    :capability-based-proof (:capability-based-proof sh05),
    :hygiene-capture-records [],
    :diagnostics [],
    :c3-syntax-object-artifact (:sh04-syntax-artifact sh05),
    :task "P06-D083",
    :expanded-syntax-stream (:expanded-syntax-stream sh05),
    :document-set ["C4"],
    :macro-safety-declarations
    {:artifact :uniform/macro-safety-declaration-records,
     :records [],
     :status :complete},
    :governing-document (input :c4-macro-governing-document),
    :execution-boundary
    {:macro-authority :uniform,
     :c4-stage0-adapter :compatibility-only,
     :target-source-reread? false,
     :self-hosting-credit? false},
    :macro-expansion-input
    {:artifact :uniform/macro-expansion-input,
     :syntax-root
     (get-in sh05 [:sh04-syntax-artifact :syntax-stream-id]),
     :profile :meta,
     :target :jvm,
     :hermetic true},
    :macro-environment (:macro-environment sh05),
    :kind :uniform/stage0-c4-macro-expansion-artifact,
    :generated-origin-source-map (:generated-origin-source-map sh05),
    :macro-expansion-trace (:macro-expansion-trace sh05),
    :sh05-macro-expansion-artifact sh05}
   artifact-id
   (sh05-c4-compatibility-artifact-id artifact-base)]
  (assoc artifact-base :artifact-id artifact-id)))

(defn
 compiler-source-path?
 [source-path operations]
 (let
  [sh05-macro-resolve-source-path
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-resolve-source-path)
   anchor
   (io/file (sh05-macro-resolve-source-path))
   repository-root
   (loop
    [directory (.getParentFile anchor)]
    (cond
     (nil? directory)
     nil
     (.isFile (io/file directory "deps.edn"))
     directory
     :else
     (recur (.getParentFile directory))))
   root
   (.toPath
    (.getCanonicalFile
     (io/file
      (or repository-root (io/file "."))
      "bootstrap/uniform/src")))
   candidate
   (.toPath (.getCanonicalFile (io/file source-path)))]
  (.startsWith candidate root)))

(defn
 legacy-position?
 [form operations]
 (let
  [sh05-form-contains-legacy-macro-position?
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-form-contains-legacy-macro-position?)]
  (cond
   (seq? form)
   (or
    (contains? '#{-> when defmacro} (first form))
    (some sh05-form-contains-legacy-macro-position? form))
   (map? form)
   (some
    sh05-form-contains-legacy-macro-position?
    (mapcat identity form))
   (coll? form)
   (some sh05-form-contains-legacy-macro-position? form)
   :else
   false)))

(defn
 source-eligible?
 [source-path module forms operations]
 (let
  [sh05-authoritative-compiler-source-path?
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-authoritative-compiler-source-path?)
   sh05-form-contains-legacy-macro-position?
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-form-contains-legacy-macro-position?)]
  (and
   (sh05-authoritative-compiler-source-path? source-path)
   (empty? (:requires module))
   (empty? (:imports module))
   (every?
    (fn
     [form]
     (and (seq? form) (contains? '#{defn ns def} (first form))))
    forms)
   (not-any? sh05-form-contains-legacy-macro-position? forms))))

(defn
 compile-source
 [source-path source-text operations]
 (let
  [compiler-c2-reader-source-artifact
   (.valAt
    ^clojure.lang.ILookup operations
    :compiler-c2-reader-source-artifact)
   compiler-c4-stage0-legacy-source-artifact
   (.valAt
    ^clojure.lang.ILookup operations
    :compiler-c4-stage0-legacy-source-artifact)
   parse-module
   (.valAt ^clojure.lang.ILookup operations :parse-module)
   sh05-bounded-authoritative-source?
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-bounded-authoritative-source?)
   sh05-c4-compatibility-artifact
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-c4-compatibility-artifact)
   sh05-macro-source-artifact
   (.valAt
    ^clojure.lang.ILookup operations
    :sh05-macro-source-artifact)
   c2
   (compiler-c2-reader-source-artifact source-path source-text)
   forms
   (:parsed-semantic-values c2)
   module
   (parse-module source-path forms)]
  (if
   (sh05-bounded-authoritative-source? source-path module forms)
   (sh05-c4-compatibility-artifact
    source-path
    (sh05-macro-source-artifact source-path source-text))
   (compiler-c4-stage0-legacy-source-artifact
    source-path
    source-text))))

(defn
 verify
 ([artifact allow-missing-proof? invocation operations]
  (verify artifact allow-missing-proof? invocation :pinned operations))
 ([artifact allow-missing-proof? invocation source-mode operations]
  (with-macro-operation
   (get-in artifact [:provenance :source-path])
   source-mode
   operations
   (fn
    []
    (letfn
     [(semantic-late-sh05-macro-artifact-verification*-carrier
     [state]
    (let
     [input
      ^{:line 48, :column 42}
      (.valAt ^clojure.lang.ILookup operations :input)
      c3-artifact-id
      (.valAt ^clojure.lang.ILookup operations :c3-artifact-id)
      c3-syntax-capability-proof
      (.valAt
       ^clojure.lang.ILookup operations
       :c3-syntax-capability-proof)
      c3-syntax-stream-reader-products-authentic?
      (.valAt
       ^clojure.lang.ILookup operations
       :c3-syntax-stream-reader-products-authentic?)
      p15-s23-stage2-sh02-descriptor-envelope-verify!
      (.valAt
       ^clojure.lang.ILookup operations
       :p15-s23-stage2-sh02-descriptor-envelope-verify!)
      sh03-reader-authenticated-envelope-options
      (.valAt
       ^clojure.lang.ILookup operations
       :sh03-reader-authenticated-envelope-options)
      sh05-macro-current-binding!
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-macro-current-binding!)
      sh05-macro-envelope-summary
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-macro-envelope-summary)
      sh05-macro-uniform-verifier-report
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-macro-uniform-verifier-report)
      sh05-macro-sh02-descriptor
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-macro-sh02-descriptor)
      {:keys [artifact  invocation]}
      state
      source-path
      (get-in artifact [:provenance :source-path])
      boundary
      (:uniform-macro-boundary artifact)
      c3-artifact
      (:authenticated-sh04-artifact boundary)
      c3-boundary
      (:uniform-syntax-boundary c3-artifact)
      ae-options
      (when
       invocation
       (sh03-reader-authenticated-envelope-options
        source-path
        invocation))
      binding
      (sh05-macro-current-binding! source-path invocation source-mode)
      plan-binding
      (:plan-binding boundary)
      trusted-source-provenance
      (select-keys binding [:source-mode :revision-status :source-authority])
      artifact-source-provenance
      (select-keys plan-binding [:source-mode :revision-status :source-authority])
      expected-boundary-provenance
      (if (= :development-current source-mode)
       {:macro-source-mode :development-current,
        :macro-revision-status :development-unadmitted,
        :macro-source-authority :development-current}
       {})
      observed-boundary-provenance
      (select-keys
       (:execution-boundary artifact)
       [:macro-source-mode :macro-revision-status :macro-source-authority])
      source-provenance-current?
      (and
       (= trusted-source-provenance artifact-source-provenance)
       (= expected-boundary-provenance observed-boundary-provenance))
      uniform-verifiers
      (try
       (sh05-macro-uniform-verifier-report
        source-path boundary invocation source-mode)
       (catch
        InterruptedException
        interrupted
        (.interrupt (Thread/currentThread))
        (throw interrupted))
       (catch
        Throwable
        _
        {:template {:status :failed}, :resolved {:status :failed}}))
      output-envelope-ok?
      (try
       (=
        :passed
        (apply
         p15-s23-stage2-sh02-descriptor-envelope-verify!
         (cond->
          [(:authenticated-envelope boundary)
           (input :sh05-macro-envelope-stage)
           (input :sh05-macro-sealed-artifact-kind)
           (:authenticated-envelope-descriptor boundary)
           source-path]
          ae-options
          (conj ae-options))))
       (catch
        InterruptedException
        interrupted
        (.interrupt (Thread/currentThread))
        (throw interrupted))
       (catch Throwable _ false))
      embedded-descriptor
      (:authenticated-envelope-descriptor boundary)
      expected-descriptor
      (try
       (sh05-macro-sh02-descriptor
        source-path
        binding
        (sh05-macro-envelope-summary artifact))
       (catch
        InterruptedException
        interrupted
        (.interrupt (Thread/currentThread))
        (throw interrupted))
       (catch Throwable _ nil))
      descriptor-current?
      (= expected-descriptor embedded-descriptor)
      default-c3-proof-ops?
      (and (some? (:c2-reader-artifact c3-artifact))
           (identical? c3-syntax-capability-proof
                       (find-var 'uniform.bootstrap/c3-syntax-capability-proof))
           (identical? c3-syntax-stream-reader-products-authentic?
                       (find-var 'uniform.bootstrap/c3-syntax-stream-reader-products-authentic?)))
      cached-c3-proof
      (when default-c3-proof-ops?
        (try
         (c3-syntax-capability-proof c3-artifact invocation)
         (catch
          InterruptedException
          interrupted
          (.interrupt (Thread/currentThread))
          (throw interrupted))
         (catch Throwable _ ::c3-proof-failed)))
      sh03-current?
      (if (and default-c3-proof-ops? (map? cached-c3-proof))
       (true? (:reader-products-authentic? cached-c3-proof))
       (try
        (true?
         (c3-syntax-stream-reader-products-authentic?
          (:syntax-object-stream c3-artifact)
          (:c2-reader-artifact c3-artifact)
          c3-boundary
          invocation))
        (catch
         InterruptedException
         interrupted
         (.interrupt (Thread/currentThread))
         (throw interrupted))
        (catch Throwable _ false)))
      sh04-current?
      (try
       (and
        (= (:artifact-id c3-artifact) (c3-artifact-id c3-artifact))
        (=
         :complete
         (:status
          (if default-c3-proof-ops?
           (if (= ::c3-proof-failed cached-c3-proof)
            nil
            cached-c3-proof)
           (c3-syntax-capability-proof c3-artifact invocation)))))
       (catch
        InterruptedException
        interrupted
        (.interrupt (Thread/currentThread))
        (throw interrupted))
       (catch Throwable _ false))
      template-passed?
      (= :passed (get-in uniform-verifiers [:template :status]))
      resolved-passed?
      (= :passed (get-in uniform-verifiers [:resolved :status]))]
     (clojure.core/assoc
      state
      :source-path
      source-path
      :boundary
      boundary
      :c3-artifact
      c3-artifact
      :c3-boundary
      c3-boundary
      :uniform-verifiers
      uniform-verifiers
      :output-envelope-ok?
      output-envelope-ok?
      :binding
      binding
      :source-provenance-current?
      source-provenance-current?
      :embedded-descriptor
      embedded-descriptor
      :expected-descriptor
      expected-descriptor
      :descriptor-current?
      descriptor-current?
      :sh03-current?
      sh03-current?
      :sh04-current?
      sh04-current?
      :template-passed?
      template-passed?
      :resolved-passed?
      resolved-passed?)))
    (semantic-late-sh05-macro-artifact-verification*-expansion-replay
     [state]
    (let
     [input
      ^{:line 48, :column 42}
      (.valAt ^clojure.lang.ILookup operations :input)
      parse-module
      (.valAt ^clojure.lang.ILookup operations :parse-module)
      sh05-defn-form?
      (.valAt ^clojure.lang.ILookup operations :sh05-defn-form?)
      sh05-expanded-syntax-object
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-expanded-syntax-object)
      sh05-expanded-syntax-stream-id
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-expanded-syntax-stream-id)
      sh05-macro-trace-id
      (.valAt ^clojure.lang.ILookup operations :sh05-macro-trace-id)
      sh05-package-trace
      (.valAt ^clojure.lang.ILookup operations :sh05-package-trace)
      sh05-source-syntax-stream
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-source-syntax-stream)
      {:keys
       [artifact
        source-path
        boundary
        c3-artifact
        binding
        source-provenance-current?
        template-passed?
        resolved-passed?]}
      state
      runs
      (:expansion-runs boundary)
      input-forms
      (get-in
       c3-artifact
       [:c2-reader-artifact :parsed-semantic-values])
      input-syntax
      (sh05-source-syntax-stream c3-artifact)
      input-module
      (parse-module source-path input-forms)
      expected-expanded-stream
      (loop
       [forms
        input-forms
        syntaxes
        input-syntax
        remaining-runs
        runs
        result
        []]
       (if-let
        [form (first forms)]
        (let
         [syntax
          (first syntaxes)
          run
          (when (sh05-defn-form? form) (first remaining-runs))]
         (recur
          (rest forms)
          (rest syntaxes)
          (if run (rest remaining-runs) remaining-runs)
          (conj result (sh05-expanded-syntax-object syntax form run))))
        (when (and (empty? syntaxes) (empty? remaining-runs)) result)))
      expected-trace
      (mapv
       (fn*
        [p1__1275#]
        (sh05-package-trace
         p1__1275#
         (:profile input-module)
         (:target input-module)))
       runs)
      first-run
      (first runs)
      first-run-shortcuts-current?
      (if
       first-run
       (=
        (select-keys
         boundary
         [:raw-template-result
          :resolved-expansion
          :digest-requests
          :resolved-digests])
        (select-keys
         first-run
         [:raw-template-result
          :resolved-expansion
          :digest-requests
          :resolved-digests]))
       (every?
        nil?
        ((juxt
          :raw-template-result
          :resolved-expansion
          :digest-requests
          :resolved-digests)
         boundary)))
      run-count-current?
      (= (:expanded-defn-count artifact) (count runs))
      run-storage-exact?
      (macro-run-storage/exact? runs)
      plan-binding-current?
      (=
       (select-keys
        (:plan-binding boundary)
        [:source-byte-count
         :source-content-hash
         :plan-semantic-hash
         :functions-semantic-hash
         :function-count
         :function-names-hash
         :function-shapes-hash
         :public-function-hashes
         :public-function-shapes
         :source-mode
         :revision-status
         :source-authority])
       (select-keys
        binding
        [:source-byte-count
         :source-content-hash
         :plan-semantic-hash
         :functions-semantic-hash
         :function-count
         :function-names-hash
         :function-shapes-hash
         :public-function-hashes
         :public-function-shapes
         :source-mode
         :revision-status
         :source-authority]))
      expected-macro-version
      (if (= :development-unadmitted (:revision-status binding))
        (get-in binding [:public-function-hashes 'sh05-expand-macro-template])
        (input :sh05-macro-version))
      pinned-version?
      (every?
       (fn*
        [p1__1276#]
        (=
         expected-macro-version
         (get-in p1__1276# [:resolved-expansion :macro-version])))
       runs)
      grants-current?
      (every?
       (fn
        [run]
        (let
         [log (get-in run [:resolved-expansion :build-effect-log])]
         (and
          (set/subset? (set (:requested log)) (set (:declared log)))
          (set/subset? (set (:declared log)) (set (:granted log))))))
       runs)
      trace-current?
      (and
       template-passed?
       resolved-passed?
       (= expected-trace (:macro-expansion-trace artifact))
       (=
        (:macro-expansion-trace-id artifact)
        (sh05-macro-trace-id
         source-path
         (:macro-expansion-trace artifact))))
      output-current?
      (and
       template-passed?
       resolved-passed?
       (= expected-expanded-stream (:expanded-syntax-stream artifact))
       (= (:expanded-defn-count artifact) (count runs))
       (=
        (:expanded-forms artifact)
        (mapv :form (subvec (:expanded-syntax-stream artifact) 1)))
       (=
        (:expanded-syntax-stream-id artifact)
        (sh05-expanded-syntax-stream-id
         source-path
         (:expanded-syntax-stream artifact))))
      generated-origins-current?
      (=
       (:generated-origin-source-map artifact)
       (mapv
        (fn*
         [p1__1277#]
         (select-keys p1__1277# [:output-syntax-id :generated-origin]))
        (:macro-expansion-trace artifact)))
      input-lineage-current?
      (=
       (get-in artifact [:sh04-syntax-artifact :artifact-id])
       (:artifact-id c3-artifact))]
     (clojure.core/assoc
      state
      :runs
      runs
      :input-forms
      input-forms
      :input-syntax
      input-syntax
      :input-module
      input-module
      :expected-expanded-stream
      expected-expanded-stream
      :expected-trace
      expected-trace
      :first-run
      first-run
      :first-run-shortcuts-current?
      first-run-shortcuts-current?
      :run-count-current?
      run-count-current?
      :run-storage-exact?
      run-storage-exact?
      :plan-binding-current?
      plan-binding-current?
      :source-provenance-current?
      source-provenance-current?
      :pinned-version?
      pinned-version?
      :grants-current?
      grants-current?
      :trace-current?
      trace-current?
      :output-current?
      output-current?
      :generated-origins-current?
      generated-origins-current?
      :input-lineage-current?
      input-lineage-current?)))
   (semantic-late-sh05-macro-artifact-verification*-provenance
    [state]
    (let
     [input
      ^{:line 48, :column 42}
      (.valAt ^clojure.lang.ILookup operations :input)
      sh05-expanded-graph
      (.valAt ^clojure.lang.ILookup operations :sh05-expanded-graph)
      sh05-expanded-graph-valid?
      (.valAt
       ^clojure.lang.ILookup operations
       :sh05-expanded-graph-valid?)
      sh05-macro-artifact-id
      (.valAt ^clojure.lang.ILookup operations :sh05-macro-artifact-id)
      {:keys
       [artifact
        source-path
        c3-artifact
        c3-boundary
        binding
        template-passed?
        resolved-passed?
        runs
        ]}
      state
      c3-syntax-by-id
      (into
       {}
       (map
        (juxt :syntax/id identity)
        (:syntax-object-stream c3-artifact)))
      expected-reader-binding
      (:reader-semantic-binding c3-boundary)
      expected-reader-revision
      (:reader-source-revision c3-boundary)
      expected-definition-span
      {:source (input :sh05-macro-source-relative-path),
       :byte-start 0,
       :byte-end (:source-byte-count binding)}
      run-provenance-current?
      (every?
       (fn
        [run]
        (let
         [raw-expansion
          (get-in run [:raw-template-result :expansion-template])
          resolved
          (:resolved-expansion run)
          input-id
          (:input-syntax-id resolved)
          input-syntax
          (get c3-syntax-by-id input-id)
          raw-provenance
          (:provenance raw-expansion)
          resolved-provenance
          (:provenance resolved)
          digest-provenance
          (get-in run [:digest-requests 1 :preimage :provenance])]
         (and
          input-syntax
          (=
           source-path
           (:actual-source-path raw-provenance)
           (:actual-source-path resolved-provenance)
           (:actual-source-path digest-provenance))
          (=
           (:span input-syntax)
           (:call-site-span raw-provenance)
           (:call-site-span resolved-provenance)
           (:call-site-span digest-provenance))
          (=
           (:origin input-syntax)
           (:input-origin-chain raw-provenance)
           (:input-origin-chain resolved-provenance)
           (:input-origin-chain digest-provenance))
          (=
           expected-definition-span
           (:definition-span raw-provenance)
           (:definition-span resolved-provenance)
           (:definition-span digest-provenance))
          (=
           expected-reader-binding
           (:reader-binding raw-expansion)
           (:reader-binding resolved)
           (:reader-binding raw-provenance)
           (:reader-binding resolved-provenance)
           (:reader-binding digest-provenance))
          (=
           expected-reader-revision
           (:reader-source-revision raw-expansion)
           (:reader-source-revision resolved)
           (:reader-source-revision raw-provenance)
           (:reader-source-revision resolved-provenance)
           (:reader-source-revision digest-provenance)))))
       runs)
      provenance-current?
      (and
       (= source-path (get-in artifact [:provenance :source-path]))
       (=
        (get-in
         c3-artifact
         [:c2-reader-artifact :source-unit-record :source-id])
        (get-in artifact [:provenance :source-id])))
      graph-valid?
      (sh05-expanded-graph-valid? (:expanded-syntax-graph artifact))
      graph-current?
      (=
       (:expanded-syntax-graph artifact)
       (sh05-expanded-graph
        (:expanded-syntax-stream artifact)
        (:macro-expansion-trace artifact)))
      exact-shape?
      (and
       (= (input :sh05-macro-artifact-keys) (set (keys artifact)))
       template-passed?
       resolved-passed?)
      artifact-id-current?
      (= (:artifact-id artifact) (sh05-macro-artifact-id artifact))]
     (clojure.core/assoc
      state
      :c3-syntax-by-id
      c3-syntax-by-id
      :expected-reader-binding
      expected-reader-binding
      :expected-reader-revision
      expected-reader-revision
      :expected-definition-span
      expected-definition-span
      :run-provenance-current?
      run-provenance-current?
      :provenance-current?
      provenance-current?
      :graph-valid?
      graph-valid?
      :graph-current?
      graph-current?
      :exact-shape?
      exact-shape?
      :artifact-id-current?
      artifact-id-current?)))
   (semantic-late-sh05-macro-artifact-verification*-proof
    [state]
    (let
     [{:keys
       [artifact
        allow-missing-proof?
        output-envelope-ok?
        descriptor-current?
        sh03-current?
        sh04-current?
        first-run-shortcuts-current?
        run-count-current?
        run-storage-exact?
        plan-binding-current?
        source-provenance-current?
        pinned-version?
        grants-current?
        trace-current?
        output-current?
        generated-origins-current?
        input-lineage-current?
        run-provenance-current?
        provenance-current?
        graph-valid?
        graph-current?
        exact-shape?
        artifact-id-current?]}
      state
      base-checks
      {:expanded-graph-current? graph-current?,
       :macro-version-current? pinned-version?,
       :actual-path-provenance-current? provenance-current?,
       :trace-replay-current? trace-current?,
       :exact-artifact-shape? exact-shape?,
       :macro-run-storage-exact? run-storage-exact?,
       :sh04-syntax-lineage-current? sh04-current?,
       :expanded-graph-valid? graph-valid?,
       :generated-origins-current? generated-origins-current?,
       :sh03-reader-lineage-current? sh03-current?,
       :macro-output-current? output-current?,
       :artifact-id-current? artifact-id-current?,
       :macro-plan-binding-current? plan-binding-current?,
       :macro-source-provenance-current? source-provenance-current?,
       :build-grants-current? grants-current?,
       :first-run-compatibility-view-current?
       first-run-shortcuts-current?,
       :sh02-envelope-descriptor-current? descriptor-current?,
       :macro-run-provenance-current? run-provenance-current?,
       :macro-run-count-current? run-count-current?,
       :fresh-sh02-envelope-verified? output-envelope-ok?,
       :input-lineage-current? input-lineage-current?}
      base-failed-checks
      (vec
       (keep
        (fn
         [[check-name passed?]]
         (when-not
          passed?
          (keyword
           (str/replace (clojure.core/name check-name) #"\?$" ""))))
        base-checks))
      expected-embedded-proof
      (assoc
       base-checks
       :embedded-capability-proof-current?
       true
       :artifact
       :uniform/sh05-macro-capability-proof
       :status
       (if (empty? base-failed-checks) :complete :failed)
       :failed-checks
       base-failed-checks)
      embedded-proof-current?
      (or
       (and
        allow-missing-proof?
        (nil? (:capability-based-proof artifact)))
       (= expected-embedded-proof (:capability-based-proof artifact)))
      checks
      (assoc
       base-checks
       :embedded-capability-proof-current?
       embedded-proof-current?)
      failed-checks
      (vec
       (keep
        (fn
         [[check-name passed?]]
         (when-not
          passed?
          (keyword
           (str/replace (clojure.core/name check-name) #"\?$" ""))))
        checks))]
     (clojure.core/assoc
      state
      :base-checks
      base-checks
      :base-failed-checks
      base-failed-checks
      :expected-embedded-proof
      expected-embedded-proof
      :embedded-proof-current?
      embedded-proof-current?
      :checks
      checks
      :failed-checks
      failed-checks)))]
  (clojure.core/let
   [state-0
    {:artifact artifact,
     :allow-missing-proof? allow-missing-proof?,
     :invocation invocation}
    state-1
    (semantic-late-sh05-macro-artifact-verification*-carrier state-0)
    state-2
    (semantic-late-sh05-macro-artifact-verification*-expansion-replay
     state-1)
    state-3
    (semantic-late-sh05-macro-artifact-verification*-provenance
     state-2)
    state-4
    (semantic-late-sh05-macro-artifact-verification*-proof state-3)
    {:keys
      [
       uniform-verifiers
       checks
       failed-checks]}
     state-4]
    {:artifact :uniform/sh05-macro-artifact-verification,
     :status (if (empty? failed-checks) :passed :failed),
     :checks checks,
     :failed-checks failed-checks,
     :uniform-verifiers uniform-verifiers}))))))

(doseq
 [name (keys (:public-api namespace-contract))
  :let [operation (get (ns-interns *ns*) name)]]
 ^{:line 73, :column 10}
 (alter-meta!
  operation
  assoc
  :uniform/namespace-contract
  namespace-contract))
