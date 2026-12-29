(require '[uniform.c11-mir.source-interface :as c11-source-interface]
         '[uniform.compiler.reader-application :as reader-application])

(let [opaque-c11-construction-token (nth __uniform_bootstrap_lexical_values_119416 0)
      authenticate-checked-core-ingress! __uniform_bootstrap_lexical_119416_authenticate-checked-core-ingress
      invoke-pinned-c11-builder! __uniform_bootstrap_lexical_119416_invoke-pinned-c11-builder
      construct-authenticated-c11-mir! __uniform_bootstrap_lexical_119416_construct-authenticated-c11-mir
      construct-current-scalar-mir! __uniform_bootstrap_lexical_119416_construct-current-scalar-mir
      live-application-handoffs (java.util.IdentityHashMap.)]
  (letfn [(artifact* [checked-core context version]
            (try
              (let [ingress (authenticate-checked-core-ingress!
                             checked-core context :contained-checked-core-ingress version)]
                (p15-s23-c11-mir-v2-source-family! (:source-path context) checked-core version)
                (binding [*p15-s23-c11-mir-diagnostic-context*
                          (p15-s23-c11-mir-diagnostic-context checked-core context {})]
                  (construct-authenticated-c11-mir!
                   checked-core context ingress opaque-c11-construction-token version)))
              (catch InterruptedException error (.interrupt (Thread/currentThread)) (throw error))
              (catch StackOverflowError error
                (p15-s23-c11-mir-contain-exception! (p15-s23-c11-ingress-source-path context)
                  :contained-public-c11-constructor-host-stack error))
              (catch AssertionError error
                (p15-s23-c11-mir-contain-exception! (p15-s23-c11-ingress-source-path context)
                  :contained-public-c11-constructor-assertion error))
              (catch LinkageError error
                (p15-s23-c11-mir-contain-exception! (p15-s23-c11-ingress-source-path context)
                  :contained-public-c11-constructor-linkage error))
              (catch clojure.lang.ExceptionInfo error
                (p15-s23-c11-mir-contain-exception! (p15-s23-c11-ingress-source-path context)
                  :contained-public-c11-constructor-diagnostic error))
              (catch Exception error
                (p15-s23-c11-mir-contain-exception! (p15-s23-c11-ingress-source-path context)
                  :contained-public-c11-constructor-host-failure error))))
          (report* [artifact checked-core context version]
            (let [source-path (p15-s23-c11-ingress-source-path context)
                  sorted-policy (p15-s23-c11-carrier-sorted-policy checked-core)]
              (try
                (p15-s23-c11-mir-require-trusted-carrier!
                 source-path :public-c11-mir-verifier-ingress artifact sorted-policy)
                (p15-s23-c11-mir-bounded-value!
                 source-path :public-c11-mir-verifier-ingress artifact
                 p15-s23-c11-mir-max-final-artifact-carrier-nodes p15-s23-c11-mir-max-carrier-depth)
                (let [ingress (authenticate-checked-core-ingress!
                               checked-core context :contained-public-checked-core-verifier version)]
                  (p15-s23-c11-mir-v2-source-family! source-path checked-core version)
                  (binding [*p15-s23-c11-mir-diagnostic-context*
                            (p15-s23-c11-mir-diagnostic-context checked-core context artifact)]
                    (p15-s23-c11-mir-validate-final-artifact! artifact checked-core context version)
                    (let [binding (p15-s23-c11-mir-source-binding!
                                         (:source-path context) (:requested-target context) version
                                         (when (contains? #{2 3} version) :development-current))
                          _ (p15-s23-c11-mir-require!
                             (and (= (p15-s23-c11-mir-source-rule-record binding) (:source-rule artifact))
                                  (= (:source-path binding) (get-in artifact [:provenance :actual-paths :c11-source])))
                             "C11-VERIFY" (:source-path context) artifact :fresh-pinned-c11-source-rule-and-path)
                          replay (invoke-pinned-c11-builder!
                                  checked-core context binding :verification-replay opaque-c11-construction-token)
                          replay-verifier (p15-s23-c11-mir-validate-constructed! (:source-path context) checked-core replay)
                          verifier-record (p15-s23-c11-independent-verifier-record replay-verifier version (:source-policy ingress))
                          replay-module (p15-s23-c11-mir-finalize
                                         replay checked-core verifier-record (p15-s23-c11-mir-scope-record version) version (:source-policy ingress))
                          expected (p15-s23-c11-mir-final-artifact-base
                                    checked-core context ingress binding replay replay-verifier version)]
                      (p15-s23-c11-mir-require!
                       (= (p15-s23-c11-mir-path-neutral-value replay-module)
                          (p15-s23-c11-mir-path-neutral-value (:mir-module artifact)))
                       "C11-VERIFY" (:source-path context) artifact :independent-uniform-replay-semantic-parity)
                      (p15-s23-c11-mir-require-strict-structure!
                       (:source-path context) (p15-s23-c11-mir-path-neutral-value replay-module)
                       (p15-s23-c11-mir-path-neutral-value (:mir-module artifact))
                       :type-sensitive-independent-uniform-replay-parity)
                      (p15-s23-c11-mir-require-strict-structure!
                       (:source-path context) expected artifact :type-sensitive-contextual-c11-artifact-parity)
                      (p15-s23-c11-mir-versioned-record
                       {:artifact :uniform/c11-mir-verification-report :status :passed
                        :mir-id (:mir-id artifact) :checked-core-artifact-id (:artifact-id checked-core)
                        :checked-core-ingress ingress
                        :checked-core-request-binding-provenance
                        (p15-s23-c11-mir-expected-request-binding-provenance checked-core context)
                        :source-rule (p15-s23-c11-mir-source-rule-record binding)
                        :semantic-replay-parity :passed :invocation-audit :not-available
                        :execution-count :not-claimed :live-invocation-claim? false
                        :execution-tcb :clojure-stage0-rule-runner :independent-verifier replay-verifier
                        :b1-preflight (:b1-preflight artifact)
                        :actual-path-context {:source (:source-path context) :c11-source (:source-path binding)}} version))))
                (catch InterruptedException error (.interrupt (Thread/currentThread)) (throw error))
                (catch StackOverflowError error
                  (p15-s23-c11-mir-contain-exception! source-path :contained-public-c11-verifier-host-stack error))
                (catch AssertionError error
                  (p15-s23-c11-mir-contain-exception! source-path :contained-public-c11-verifier-assertion error))
                (catch LinkageError error
                  (p15-s23-c11-mir-contain-exception! source-path :contained-public-c11-verifier-linkage error))
                (catch clojure.lang.ExceptionInfo error
                  (p15-s23-c11-mir-contain-exception! source-path :contained-public-c11-verifier-diagnostic error))
                (catch Exception error
                  (p15-s23-c11-mir-contain-exception! source-path :contained-public-c11-verifier-host-failure error)))))]
    (defn- application-syntax-preserves-reader-records?
      [records syntax]
      (and (= (count records) (count syntax))
           (every?
            true?
            (map
             (fn [record syntax-record]
               (and (identical? (:form record) (:form syntax-record))
                    (identical? (:span record) (:span syntax-record))
                    (identical? (:metadata record) (:metadata syntax-record))
                    (identical? (:reader-origin record)
                                (:reader-origin syntax-record))
                    (identical? (:generated-origin record)
                                (:generated-origin syntax-record))
                    (= (contains? record :form-id)
                       (contains? syntax-record :form-id))
                    (or (not (contains? record :form-id))
                        (= (:form-id record) (:form-id syntax-record)))))
             records syntax))))
    (defn- application-stage0-syntax
      "Read one immutable source snapshot through the ordinary ordered Stage0
       reader and its Stage0 syntax-object projection. This is a preflight
       seam only: it does not claim C2/C3 owner authentication or downstream
       compiler evidence."
      [source-path source-text]
      (binding [*authenticated-source-form-records* nil
                *read-eval* false]
        (let [records (read-source-form-records source-path source-text)
              forms (mapv :form records)
              _ (validate-ns-syntax! source-path forms)
              module-context (reader-module-context forms)
              syntax (syntax-object-stream source-path records module-context)
              syntax-forms (mapv :form syntax)]
          (when-not (application-syntax-preserves-reader-records?
                     records syntax)
            (diagnostics/fail!
             "U01-STAGE0-SYNTAX"
             "Stage0 syntax projection did not preserve each exact reader form by identity"
             {:source-span (source-span/source-span source-path 0)
              :facts {:record-count (count records)
                      :syntax-count (count syntax)}}))
          {:records records
           :forms syntax-forms
           :syntax syntax
           :module-context module-context})))

    (defn- application-has-plural-targets?
      [forms]
      (let [ns-form (first forms)]
        (and (reader-namespace/ns-form? ns-form)
             (some #(and (seq? %) (= :targets (first %)))
                   (drop 2 ns-form)))))

    (defn- application-policy-preflight
      "Return nil for the legacy singular/no-target route. For a plural source
       declaration, validate the complete source policy and optional target
       request before the C2/SH03 path can run."
      [source-path source-text requested-target]
      (let [{:keys [forms]} (application-stage0-syntax
                             source-path source-text)
            selection (reader-conditionals/receipt-for source-path source-text)]
        (cond
          ;; Only an R2 projection admits a general plural declaration.
          ;; The projection owner rejects D-12's shared M1 target pair.
          (and (:portable? selection) (application-has-plural-targets? forms))
          (when (and requested-target
                     (not= requested-target (get-in selection [:descriptor :target])))
            (diagnostics/fail! "RC-TARGET" "Destination differs from the requested target."
                               {:source-span (source-span/source-span source-path 0)
                                :facts {:requested-target requested-target
                                        :descriptor (:descriptor selection)}}))

          (application-has-plural-targets? forms)
          (if (some? requested-target)
            (reader-namespace/validate-source-target-request!
             source-path forms requested-target)
            (reader-namespace/source-target-policy source-path forms))

          :else
          (reader-namespace/reject-legacy-target-declarations! source-path forms))))

    (defn- application-compiler-policy
      "The policy reader cannot confer a compiler diagnostic. On a lexical
       refusal check the explicit request, if any, before replaying C2
       on the same snapshot. If C2 finds no fault the preflight refusal
       still stands."
      [source-path source-text requested-target before-replay!]
      (try
        (application-policy-preflight source-path source-text requested-target)
        (catch clojure.lang.ExceptionInfo failure
          (when-let [id (:id (ex-data failure))]
            (when (some #(= id (:remapped-from %))
                        (vals p15-s23-stage2-reader-compatibility-diagnostic-map))
              (when before-replay! (before-replay!))
              (p15-s23-with-stage2-plan-emission-context
               #(compiler-c2-reader-source-artifact
                 source-path source-text (reader-project-context-for-source source-path)
                 nil nil (sh03-reader-resolve-source-path)))))
          (throw failure))))

    (defn- target-policy-request-mismatch!
      [source-path reason]
      (diagnostics/fail!
       "U01-REQUEST-MISMATCH"
       "application request must be a closed plain policy record and match the source-owned request"
       {:source-span (source-span/source-span source-path 0)
        :facts {:reason reason}
        :remediation "For the P2 scalar-select request, provide exactly :profile :core, one declared :target, empty :effects and :capabilities, and :safety :safe."}))

    (defn- target-policy-plain-policy-map?
      [policy]
      (contains? #{clojure.lang.PersistentArrayMap
                   clojure.lang.PersistentHashMap}
                 (class policy)))

    (defn- target-policy-plain-keyword-set?
      [value]
      (and (= clojure.lang.PersistentHashSet (class value))
           (every? keyword? value)))

    (defn- target-policy-check-request-shape!
      "Reject custom carriers before reading any application-policy field.
       Returns the original immutable request after a closed, keyword-keyed
       shape check so existing singular handling can preserve its semantics."
      [source-path policy]
      (when-not (target-policy-plain-policy-map? policy)
        (target-policy-request-mismatch! source-path :non-plain-request))
      (let [policy-keys (vec (keys policy))]
        (when-not (and (nil? (meta policy))
                       (= 5 (count policy-keys))
                       (every? keyword? policy-keys)
                       (= #{:profile :target :effects :capabilities :safety}
                          (set policy-keys)))
          (target-policy-request-mismatch! source-path :request-shape)))
      (let [profile (get policy :profile)
            target (get policy :target)
            effects (get policy :effects)
            capabilities (get policy :capabilities)
            safety (get policy :safety)]
        (when-not (and (keyword? profile)
                       (keyword? target)
                       (target-policy-plain-keyword-set? effects)
                       (target-policy-plain-keyword-set? capabilities)
                       (keyword? safety))
          (target-policy-request-mismatch! source-path :request-shape)))
      policy)

    (defn- check-request-before-reader-replay!
      "Unreadable source cannot authorize a target. Preserve the explicit
       hosted check and recognize plain core requests for shape checks only.
       Source membership and policy matching require a readable declaration."
      [source-path policy]
      (if (and (target-policy-plain-policy-map? policy)
               (every? keyword? (keys policy))
               (= :core (:profile policy)))
        (target-policy-check-request-shape! source-path policy)
        (p15-s23-application-request! source-path policy)))

    (defn- target-policy-require-source-request-match!
      [source-path source-policy request]
      (when-not (= (:profile source-policy) (:profile request))
        (target-policy-request-mismatch! source-path :profile-mismatch))
      (when-not (some #{(:target request)} (:declared-targets source-policy))
        (target-policy-request-mismatch! source-path :target-mismatch))
      (when-not (= (:effects source-policy) (:effects request))
        (target-policy-request-mismatch! source-path :effects-mismatch))
      (when-not (= (:capabilities source-policy) (:capabilities request))
        (target-policy-request-mismatch! source-path :capabilities-mismatch))
      (when-not (= (:safety source-policy) (:safety request))
        (target-policy-request-mismatch! source-path :safety-mismatch))
      nil)

    (defn- reject-admitted-policy-downstream!
      [source requested-target policy]
      (diagnostics/fail!
       "U01-DOWNSTREAM-NOT-AVAILABLE"
       "source target policy is admitted, but production target construction is not available at this boundary"
       {:source-span (source-span/source-span (:path source) 0)
        :facts {:module (:module policy)
                :fragment (:fragment policy)
                :declared-targets (:declared-targets policy)
                :requested-target requested-target
                :product :not-built}
        :remediation "Use target-policy for policy-only admission; target construction requires the separately integrated target compiler."}))

    (defn- preflight-runtime-source-target!
      "Recheck the actual runtime packet input, including in-memory callers.
       An earlier CLI path check cannot authorize changed or substituted text."
      [source-path source-text requested-target]
      (when-let [policy (application-policy-preflight
                         source-path source-text requested-target)]
        (reject-admitted-policy-downstream!
         {:path source-path} requested-target policy)))

    (defn preflight-compile-source-target!
      "Preflight an actual compile request before C2/SH03. Legacy singular and
       omitted-target source remains on its existing path; an admitted plural
       scalar-select request receives a distinct downstream-unavailable
       refusal because this entrypoint does not yet build either target."
      [source-path requested-target]
      (let [source (p15-s23-application-source-snapshot! source-path)
            policy (if (= requested-target :js-ts)
                     (application-compiler-policy
                      (:path source) (:text source) requested-target nil)
                     (application-policy-preflight
                      (:path source) (:text source) requested-target))]
        (when policy
          (reject-admitted-policy-downstream!
           source requested-target policy))))

    (defn authorize-source-target
      "Admit one source-declared scalar-select target request at the ordered
       Stage0 policy boundary. This is source-policy evidence only. It stops
       before the current C2/SH03 owner check, C6-C10, C11, backend lowering,
       executable construction, image installation and execution."
      [source-path requested-target]
      (binding [*print-length* nil *print-level* nil *print-meta* false
                *print-dup* false *print-readably* true
                *print-namespace-maps* false]
        (when-not (and (string? source-path)
                       (p15-s23-c6c10-valid-unicode-string? source-path)
                       (str/ends-with? source-path ".uform")
                       (uniform-source? source-path))
          (diagnostics/fail!
           "U01-SOURCE-PATH"
           "target policy admission requires an actual .uform source path"
           {:source-span (source-span/source-span
                          (if (string? source-path) source-path "<target-policy>") 0)
            :requested-source-path source-path
            :remediation "Provide one existing .uform source file."}))
        (let [raw-before (c2-pass-cache/source-snapshot! source-path)
              source (p15-s23-application-source-snapshot! source-path)
              path (:path source)
              raw-before-bytes (:bytes raw-before)
              raw-before-text
              (sh03-reader-strict-source-text!
               path path raw-before-bytes)
              source-bound-to-raw-before?
              (and (= path (:canonical-path raw-before))
                   (= (:content-hash source) (:bytes-hash raw-before))
                   (= (:byte-count source) (:byte-count raw-before))
                   (= (:text source) raw-before-text))
              _ (when-not source-bound-to-raw-before?
                  (diagnostics/fail!
                   "U01-SOURCE-IDENTITY"
                   "source reader input does not match the captured source bytes"
                   {:source-span (source-span/source-span path 0)
                    :facts {:source-content-hash (:content-hash source)
                            :captured-byte-hash (:bytes-hash raw-before)
                            :source-byte-count (:byte-count source)
                            :captured-byte-count (:byte-count raw-before)
                            :same-strict-utf8-text? (= (:text source) raw-before-text)}}))
              owner-sources (p15-s23-c6c10-application-owner-sources)
              syntax-products (application-stage0-syntax
                               path (:text source))
              policy
              (reader-namespace/validate-source-target-request!
               path (:forms syntax-products) requested-target)
              raw-after (c2-pass-cache/source-snapshot! path)
              after (p15-s23-application-source-snapshot! path)
              raw-bytes-stable?
              (java.util.Arrays/equals
               ^bytes raw-before-bytes ^bytes (:bytes raw-after))
              source-stable?
              (and raw-bytes-stable?
                   (= path (:canonical-path raw-after))
                   (= (:path source) (:path after))
                   (= (:content-hash source) (:content-hash after))
                   (= (:bytes-hash raw-before) (:bytes-hash raw-after))
                   (= (:byte-count source) (:byte-count after))
                   (= (:byte-count raw-before) (:byte-count raw-after))
                   (= (:text source) (:text after)))
              _ (when-not source-stable?
                  (diagnostics/fail!
                   "U01-SOURCE-IDENTITY"
                   "source bytes changed during target policy admission"
                   {:source-span (source-span/source-span path 0)
                    :facts {:before-content-hash (:content-hash source)
                            :after-content-hash (:content-hash after)
                            :before-byte-count (:byte-count source)
                            :after-byte-count (:byte-count after)
                            :same-raw-bytes? raw-bytes-stable?
                            :same-strict-utf8-text? (= (:text source) (:text after))}}))
              _ (p15-s23-c6c10-recheck-application-owners!
                 path owner-sources)]
          ;; Resolve the caller's requested path again at the end. If an alias
          ;; was rebound while admission ran, do not issue a receipt for a
          ;; different current path than the one captured at entry.
          (let [requested-after (c2-pass-cache/source-snapshot! source-path)
                requested-path-stable?
                (= path (:canonical-path requested-after))
                requested-bytes-stable?
                (java.util.Arrays/equals
                 ^bytes raw-before-bytes ^bytes (:bytes requested-after))]
            (when-not (and requested-path-stable? requested-bytes-stable?)
              (diagnostics/fail!
               "U01-SOURCE-IDENTITY"
               "requested source path no longer names the admitted source snapshot"
               {:source-span (source-span/source-span path 0)
                :facts {:same-canonical-path? requested-path-stable?
                        :same-raw-bytes? requested-bytes-stable?
                        :captured-byte-count (:byte-count raw-before)
                        :requested-byte-count (:byte-count requested-after)}})))
          {:artifact :uniform/source-target-admission
           :schema-version 1
           :status :admitted
           :source {:content-hash (:content-hash source)
                    :byte-count (:byte-count source)}
           :policy policy
           :request {:target requested-target
                     :product :not-built}
           :rechecks {:source :same-bytes
                      :compiler-owners :same}})))

    (defn- p15-s23-current-source-to-verified-mir*
      [source-path policy discover-policy?]
      (binding [*print-length* nil *print-level* nil *print-meta* false
                *print-dup* false *print-readably* true *print-namespace-maps* false
                *application-reader-owner* (atom nil)]
      (let [source (p15-s23-application-source-snapshot! source-path)
            path (:path source)
            source-policy-admission
            (application-compiler-policy
             path (:text source) nil
             (when-not discover-policy?
               #(check-request-before-reader-replay! source-path policy)))
            _ (when source-policy-admission
                (if discover-policy?
                  (target-policy-request-mismatch! path :missing-target)
                  (let [request
                        (target-policy-check-request-shape! path policy)]
                    (target-policy-require-source-request-match!
                     path source-policy-admission request)
                    (reject-admitted-policy-downstream!
                     source (:target request) source-policy-admission))))
            _ (when-not discover-policy?
                (p15-s23-application-request! source-path policy))
            stage0-selection (reader-conditionals/receipt-for path (:text source))
            ;; Ingress and replay both authenticate SH-02's source and emitter.
            ;; Share the compiled owner within this request; both passes still
            ;; execute the builder and verifier on their own inputs.
            fresh (p15-s23-with-stage2-plan-emission-context
                   #(if discover-policy?
                      (p15-s23-c6c10-current-scalar-construction path (:text source))
                      (p15-s23-c6c10-current-scalar-construction path (:text source) policy)))
            checked-core (:artifact fresh)
            context (:context fresh)
            mir (binding [*p15-s23-c11-mir-diagnostic-context*
                          (p15-s23-c11-mir-diagnostic-context checked-core context {})]
                  (construct-current-scalar-mir!
                   checked-core context opaque-c11-construction-token))
            selection (reader-conditionals/receipt-for path (:text source))
            _ (reader-application/check-selection!
               path stage0-selection selection (get-in fresh [:source-policy-receipt :policy :target]))
            result
            {:artifact :uniform/compiler-application :schema-version 1 :status :accepted
             :source (dissoc source :text)
             :source-target (get-in fresh [:source-policy-receipt :policy :target])
             :checked-core checked-core :mir-module (:mir-module mir)
             :core-verification (:uniform-verification fresh)
             :mir-verification (:verification mir)
             :source-policy-receipt (:source-policy-receipt fresh)
             :compiler-bindings {:c6-c10 (:source-binding fresh) :c11 (:source-binding mir)}
             :compiler-host {:implementation :clojure-stage0-seed :target :jvm :self-hosted? false}
             :nonclaims [:target-emission
                         :independent-acceptance :self-hosting :seed-retirement]}
            result (cond-> result selection (assoc :reader-selection selection))]
        (p15-s23-c11-mir-require-strict-structure!
         path source (p15-s23-application-source-snapshot! path) :application-stable-source)
        (p15-s23-c6c10-recheck-application-owners!
         path (get-in fresh [:source-policy-receipt :owner-sources]))
        (p15-s23-application-recheck-c11! path (:source-binding mir))
        (assoc result :artifact-id
               (p15-s23-c6c10-canonical-digest
                path {:domain :uniform/compiler-application-v1 :artifact result})))))

    (let [construct! p15-s23-current-source-to-verified-mir*
          compare! reader-application/portable-evidence!]
      (letfn [(build! [source-path policy discover?]
                (let [primary (construct! source-path policy discover?)
                      path (get-in primary [:source :path])]
                  (if-not (get-in primary [:reader-selection :portable?])
                    primary
                    (let [evidence (compare! path primary construct!)
                          product (assoc (dissoc primary :artifact-id) :portable-api evidence)]
                      (p15-s23-c11-mir-require-strict-structure!
                       path (:source primary)
                       (dissoc (p15-s23-application-source-snapshot! path) :text)
                       :application-stable-source)
                      (p15-s23-c6c10-recheck-application-owners!
                       path (get-in primary [:source-policy-receipt :owner-sources]))
                      (p15-s23-application-recheck-c11! path (get-in primary [:compiler-bindings :c11]))
                      (assoc product :artifact-id
                             (p15-s23-c6c10-canonical-digest
                              path {:domain :uniform/compiler-application-v1 :artifact product}))))))]
        (defn p15-s23-current-source-to-verified-mir
          "Build each configuration from source under C11 authority.
           No accepted artifact, report, binding, plan or token is a caller input."
          ([source-path]
           (reader-conditionals/with-fresh-receipts #(build! source-path nil true)))
          ([source-path policy]
           (if (and (string? source-path) (target-policy-plain-policy-map? policy)
                    (keyword? (:target policy)))
             (reader-conditionals/with-request source-path (:target policy)
               (fn [] (reader-conditionals/with-fresh-receipts
                        #(build! source-path policy false))))
             (build! source-path policy false))))))

    (let [construct-source p15-s23-current-source-to-verified-mir]
      (defn- p15-s23-confirm-reader-build!
        "Bind hosted compilation and execution to the same source and matrix
         as the checked application. No caller-provided export table can
         satisfy the portable API check."
        [path source-text]
        (when-let [selection (reader-conditionals/receipt-for path source-text)]
          (reader-application/recheck-owners! path selection)
          (if-not (:portable? selection)
            {:reader-selection selection}
            (let [matrix (reader-application/coverage! path selection)
                  mode (if (get-in selection [:descriptor :locked?]) :reproducible :local)
                  product
                  (binding [*authenticated-source-form-records* nil]
                    (reader-conditionals/with-build path matrix mode
                      #(construct-source path)))
                  replay (:reader-selection product)]
              (reader-application/check-selection!
               path selection replay (:source-target product))
              (when-not (= :passed (get-in product [:portable-api :status]))
                (diagnostics/fail! "RC-PORTABILITY" "Missing portable API verification."
                                   {:source-span (source-span/source-span path 0)}))
              (select-keys product [:reader-selection :portable-api]))))))

    (defn p15-s23-authenticate-current-source-mir-handoff!
      "Authenticate an invocation-local source construction handoff.
       Only the original live lexical authenticator is invoked; arbitrary
       callback values never substitute for construction or verification."
      [authenticate! candidate]
      (p15-s23-c11-mir-require-trusted-carrier!
       "<compiler-application>" :application-backend-candidate candidate :reject)
      (let [path (if (string? (get-in candidate [:source :path]))
                   (get-in candidate [:source :path]) "<compiler-application>")
            authenticator (locking live-application-handoffs
                            (.get live-application-handoffs authenticate!))]
        (p15-s23-c11-mir-require!
         (some? authenticator) "C11-VERIFY" path {}
         :live-current-source-construction-handoff)
        (authenticator candidate)))

    ;; Capture the original constructor value in the same lexical authority.
    ;; Replacing the public source API Var must not register fabricated products.
    (let [construct-source p15-s23-current-source-to-verified-mir]
    (defn- p15-s23-call-with-current-source-verified-mir*
      [source-path policy consumer discover-policy?]
      (let [product (if discover-policy?
                      (construct-source source-path)
                      (construct-source source-path policy))
            path (get-in product [:source :path])
            authenticate!
            (fn [candidate]
              (p15-s23-c11-mir-require-trusted-carrier!
               path :application-backend-candidate candidate :reject)
              (p15-s23-c11-mir-require-strict-structure!
               path product candidate :application-original-construction-product)
              (p15-s23-c11-mir-require-strict-structure!
               path (:source product)
               (dissoc (p15-s23-application-source-snapshot! path) :text)
               :application-stable-source)
              (p15-s23-c6c10-recheck-application-owners!
               path (get-in product [:source-policy-receipt :owner-sources]))
              (p15-s23-application-recheck-c11!
               path (get-in product [:compiler-bindings :c11]))
              (reader-application/recheck-owners! path (:reader-selection product))
              candidate)]
        (locking live-application-handoffs
          (.put live-application-handoffs authenticate! authenticate!))
        (try
          (consumer product authenticate!)
          (finally
            (locking live-application-handoffs
              (.remove live-application-handoffs authenticate!))))))

    (defn p15-s23-call-with-current-source-verified-mir
      "Compose a backend with freshly constructed source products.
       Two arguments discover source policy; three use explicit policy."
      ([source-path consumer]
       (p15-s23-call-with-current-source-verified-mir*
        source-path nil consumer true))
      ([source-path policy consumer]
       (p15-s23-call-with-current-source-verified-mir*
        source-path policy consumer false))))

    (defn p15-s23-stage2-c11-mir-artifact
      "Existing legacy arity remains v1. The explicit header selects only a built-in contract."
      ([checked-core context] (artifact* checked-core context 1))
      ([checked-core context interface-header]
       (artifact* checked-core context (c11-source-interface/public-interface-version! interface-header))))

    (defn p15-s23-stage2-c11-mir-verification-report
      ([artifact checked-core context]
       (c11-source-interface/reject-recognized-v2-on-legacy! artifact)
       (report* artifact checked-core context 1))
      ([artifact checked-core context interface-header]
       (let [version (c11-source-interface/public-interface-version! interface-header)]
         (c11-source-interface/require-matching-artifact-version! artifact version)
         (report* artifact checked-core context version))))

    (defn p15-s23-stage2-c11-mir-verify!
      ([artifact checked-core context]
       (let [report (p15-s23-stage2-c11-mir-verification-report artifact checked-core context)]
         (p15-s23-c11-mir-require! (= :passed (:status report)) "C11-VERIFY"
           (p15-s23-c11-ingress-source-path context) artifact :c11-verification-report-status)
         :passed))
      ([artifact checked-core context interface-header]
       (let [report (p15-s23-stage2-c11-mir-verification-report artifact checked-core context interface-header)]
         (p15-s23-c11-mir-require! (= :passed (:status report)) "C11-VERIFY"
           (p15-s23-c11-ingress-source-path context) artifact :c11-verification-report-status)
         :passed)))

    (defn p15-s23-stage2-c11-mir-authentic?
      ([_artifact] false)
      ([artifact checked-core context]
       (try (= :passed (p15-s23-stage2-c11-mir-verify! artifact checked-core context))
            (catch InterruptedException error (.interrupt (Thread/currentThread)) (throw error))
            (catch StackOverflowError _ false) (catch AssertionError _ false)
            (catch LinkageError _ false) (catch Exception _ false)))
      ([artifact checked-core context interface-header]
       (try (= :passed (p15-s23-stage2-c11-mir-verify! artifact checked-core context interface-header))
            (catch InterruptedException error (.interrupt (Thread/currentThread)) (throw error))
            (catch StackOverflowError _ false) (catch AssertionError _ false)
            (catch LinkageError _ false) (catch Exception _ false))))))
