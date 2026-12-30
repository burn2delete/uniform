

(defn js-ts-backend-validate-manifest!
  ([source-path manifest]
   (js-ts-backend-fail!
    "B6-MANIFEST"
    "JS/TS manifest validation requires trusted runtime context"
    source-path manifest
    {:missing-fact :closed-runtime-validation-context}))
  ([source-path manifest closed-runtime-context]
  (let [required-top-level
        [:artifact :schema-version :backend :profile :target :module :emits
         :content-hashes :input :effects :capabilities :safety :host-globals
         :numeric-representation :nullish-policy :exception-policy
         :typescript-compiler :conformance :closed-plan-runtime
         :manifest-hash
         :clojure-seed-boundary?
         :self-hosted? :release-grade? :diagnostics]
        missing (vec (remove #(contains? manifest %) required-top-level))
        runtime-version (get-in manifest [:target :runtime-version])
        valid-target?
        (and (string? runtime-version)
             (boolean (re-matches #"v20(?:\.[0-9]+){1,2}" runtime-version))
             (= {:runtime js-ts-backend-runtime
                 :runtime-version runtime-version
                 :ecmascript js-ts-backend-ecmascript
                 :module-format js-ts-backend-module-format}
                (:target manifest)))
        valid-hashes?
        (and (= #{:javascript :typescript-declarations :source-map
                  :package-metadata}
                (set (keys (:content-hashes manifest))))
             (every? #(and (string? %)
                           (boolean
                            (re-matches #"sha256:[0-9a-f]{64}" %)))
                     (vals (:content-hashes manifest))))
        manifest-hash-valid?
        (and (string? (:manifest-hash manifest))
             (= (:manifest-hash manifest)
                (str "sha256:"
                     (sha256-hex
                      (pr-str
                       (c-backend-canonical-value
                        (update (dissoc manifest :manifest-hash)
                                :closed-plan-runtime
                                p15-s23-closed-runtime-target-semantic-record)))))))
        writes-stdout? (true? (get-in manifest [:module :side-effects]))
        stdout-authorized?
        (contains? (set (:capabilities manifest)) :io/stdout)
        host-global-valid?
        (= (if writes-stdout?
             [{:module "node:process"
               :symbol :stdout
               :effect :io/write
               :capability :io/stdout
               :representation :uint8array-bytes}]
             [])
           (:host-globals manifest))
        input (:input manifest)
        closed-plan-runtime (:closed-plan-runtime manifest)
        eligibility (:target-eligibility input)
        source-declared-target (:source-declared-target input)
        valid-input?
        (and (= #{:source-content-hash :source-declared-target
                  :requested-backend-target :target-eligibility
                  :stage2-plan-hash :compiler-driver-rule-hash
                  :runtime-rule-hash :runtime-artifact-hash
                  :expression-lowering-artifact-hash
                  :expression-lowering-source-content-hash
                  :expression-lowering-semantic-hash
                  :expression-lowering-invoked?
                  :expression-lowering-generic-bridge-residual?
                  :plan-assembly-function :plan-assembly-artifact-hash
                  :plan-assembly-source-content-hash
                  :plan-assembly-semantic-hash :plan-assembly-invoked?
                  :plan-assembly-generic-bridge-residual?}
                (set (keys input)))
             (every? #(boolean
                       (re-matches #"sha256:[0-9a-f]{64}" (str %)))
                     [(:source-content-hash input)
                      (:stage2-plan-hash input)
                      (:expression-lowering-artifact-hash input)
                      (:expression-lowering-source-content-hash input)
                      (:expression-lowering-semantic-hash input)
                      (:plan-assembly-artifact-hash input)
                      (:plan-assembly-source-content-hash input)
                      (:plan-assembly-semantic-hash input)
                      (:compiler-driver-rule-hash input)
                      (:runtime-rule-hash input)
                      (:runtime-artifact-hash input)])
             (true? (:expression-lowering-invoked? input))
             (true? (:expression-lowering-generic-bridge-residual? input))
             (= p15-s23-stage2-compiler-artifact-plan-assembly-function
                (:plan-assembly-function input))
             (= (:expression-lowering-artifact-hash input)
                (:plan-assembly-artifact-hash input))
             (= (:expression-lowering-source-content-hash input)
                (:plan-assembly-source-content-hash input))
             (= (:expression-lowering-semantic-hash input)
                (:plan-assembly-semantic-hash input))
             (true? (:plan-assembly-invoked? input))
             (true? (:plan-assembly-generic-bridge-residual? input))
             (= js-ts-backend-target (:requested-backend-target input))
             (= :accepted (:status eligibility))
             (= source-declared-target
                (:source-declared-target eligibility))
             (= js-ts-backend-target (:requested-target eligibility))
             (or (and (= js-ts-backend-target source-declared-target)
                      (= :source-and-request-agree (:selection eligibility)))
                 (and (= :jvm source-declared-target)
                      (= :explicit-bootstrap-seed-target-override
                         (:selection eligibility))
                      (true? (:bootstrap-seed-target? eligibility)))))]
    (when-not (and (empty? missing)
                   (= :uniform/js-ts-backend-manifest (:artifact manifest))
                   (= 1 (:schema-version manifest))
                   (= :uniform.backend/js-ts (:backend manifest))
                   (= :hosted (:profile manifest))
                   valid-target?
                   (= {:side-effects writes-stdout?
                       :package-boundary :standalone}
                      (:module manifest))
                   (= #{:javascript :typescript-declarations :source-map
                        :package-metadata :manifest :provenance}
                      (set (:emits manifest)))
                   (= 6 (count (:emits manifest)))
                   valid-input?
                   (= #{:declared :inferred :capabilities}
                      (set (keys (:effects manifest))))
                   (set/subset? (get-in manifest [:effects :declared] #{})
                                #{:io/write})
                   (set/subset? (get-in manifest [:effects :inferred] #{})
                                #{:io/write})
                   (set/subset? (get-in manifest [:effects :inferred] #{})
                                (get-in manifest [:effects :declared] #{}))
                   (= writes-stdout?
                      (contains? (get-in manifest [:effects :inferred] #{})
                                 :io/write))
                   (set/subset? (set (:capabilities manifest))
                                #{:io/stdout})
                   (= (set (:capabilities manifest))
                      (set (get-in manifest [:effects :capabilities])))
                   (or (not writes-stdout?)
                       (and (contains? (get-in manifest
                                               [:effects :declared] #{})
                                       :io/write)
                            (contains? (get-in manifest
                                               [:effects :inferred] #{})
                                       :io/write)))
                   (or (not writes-stdout?) stdout-authorized?)
                   host-global-valid?
                   valid-hashes?
                   manifest-hash-valid?
                   (= {:mode :hosted-scalar-spelling
                       :bytes :utf8
                       :lossy-number-lowering? false}
                      (:numeric-representation manifest))
                   (= :no-host-nullish-inputs (:nullish-policy manifest))
                   (= :no-host-exception-boundary-in-slice
                      (:exception-policy manifest))
                   (= {:available? false :required? false
                       :reason :tsc-not-installed}
                      (:typescript-compiler manifest))
                   (= {:node-check :passed
                       :stage2-differential :passed
                       :stdout-byte-exact? true
                       :source-map :partial
                       :source-map-coverage :source-unit-only
                       :per-form-origin-preserved? false
                       :b6-conforming? false}
                      (:conformance manifest))
                   (p15-s23-closed-runtime-target-record-authentic?
                    closed-plan-runtime closed-runtime-context)
                   (= :complete
                      (get-in closed-plan-runtime [:validation :status]))
                   (= 1
                      (get-in closed-plan-runtime
                              [:invocation :invocation-count]))
                   (= :complete
                      (get-in closed-plan-runtime [:execution :status]))
                   (boolean
                    (re-matches #"sha256:[0-9a-f]{64}"
                                (str (:record-hash closed-plan-runtime))))
                   (true? (:clojure-seed-boundary? closed-plan-runtime))
                   (false? (:self-hosted? closed-plan-runtime))
                   (= {:mode :safe :unsafe-islands [] :status :preserved}
                      (:safety manifest))
                   (true? (:clojure-seed-boundary? manifest))
                   (false? (:self-hosted? manifest))
                   (false? (:release-grade? manifest))
                   (= [] (:diagnostics manifest)))
      (js-ts-backend-fail!
       "B6-MANIFEST" "JS/TS artifact manifest is incomplete or contradictory"
       source-path manifest
       {:missing-fields missing
        :target-valid? valid-target?
        :input-valid? valid-input?
        :content-hashes-valid? valid-hashes?
        :manifest-hash-valid? manifest-hash-valid?
        :missing-fact :complete-js-ts-manifest})))
  :passed))

(defn- js-ts-backend-source-input-projection
  [packet source-content-hash plan-hash]
  (let [compiler-record (:stage2-compiler-artifact-record packet)
        current-runtime-development?
        (c-backend-current-runtime-development-packet? packet)]
    (cond->
     {:source-content-hash source-content-hash
      :plan-assembly-invoked? (:plan-assembly-invoked? compiler-record)
      :source-declared-target
      (get-in packet [:target-eligibility :source-declared-target])
      :plan-assembly-artifact-hash
      (:plan-assembly-artifact-hash compiler-record)
      :expression-lowering-artifact-hash (:artifact-hash compiler-record)
      :runtime-rule-hash (get-in packet [:stage2-runtime-rule :runtime-rule-hash])
      :expression-lowering-semantic-hash (:semantic-hash compiler-record)
      :expression-lowering-generic-bridge-residual?
      (:generic-bridge-residual? compiler-record)
      :plan-assembly-generic-bridge-residual?
      (:plan-assembly-generic-bridge-residual? compiler-record)
      :stage2-plan-hash plan-hash
      :requested-backend-target js-ts-backend-target
      :plan-assembly-function (:plan-assembly-function compiler-record)
      :expression-lowering-invoked? (:invoked? compiler-record)
      :runtime-artifact-hash
      (get-in packet [:stage2-runtime-rule :runtime-artifact-hash])
      :expression-lowering-source-content-hash
      (:source-content-hash compiler-record)
      :plan-assembly-semantic-hash
      (:plan-assembly-semantic-hash compiler-record)
      :plan-assembly-source-content-hash
      (:plan-assembly-source-content-hash compiler-record)
      :target-eligibility (:target-eligibility packet)}
      current-runtime-development?
      (assoc :current-runtime-development? true
             :plan-emitter-source-rule-hash
             (get-in packet [:stage2-plan-emitter-rule :source-rule-hash])
             :runtime-owner-content-hash
             (get-in packet [:stage2-runtime-rule
                             :current-runtime-development-binding
                             :runtime-source-content-hash])
             :runtime-compatibility-content-hash
             (get-in packet [:stage2-runtime-rule
                             :current-runtime-compatibility-link
                             :source-content-hash]))
      (not current-runtime-development?)
      (assoc :compiler-driver-rule-hash
             (get-in packet [:stage2-compiler-driver-rule :driver-rule-hash]))
      (:reader-build packet)
      (merge (:reader-build packet)))))

(defn js-ts-backend-validate-current-runtime-development-manifest!
  [source-path manifest expected-context authenticated-reference]
  (let [valid?
        (try
          (and
           (= :passed (:status (p15-s23-trusted-carrier-validation
                                manifest :default-only)))
           (= :passed (:status (p15-s23-trusted-carrier-validation
                                expected-context :default-only)))
           (= :passed (:status (p15-s23-trusted-carrier-validation
                                authenticated-reference :default-only)))
           (map? manifest)
           (map? expected-context)
           (map? authenticated-reference)
           (let [runtime-context (:closed-runtime-context expected-context)
                 source-text (:source-text runtime-context)
                 source-hash (:source-content-hash runtime-context)
                 plan (:plan authenticated-reference)
                 runtime-rule (:stage2-runtime-rule authenticated-reference)
                 target-record
                 (current-runtime-development-target-record-from-authenticated-packet
                  authenticated-reference)
                 plan-hash
                 (c4-artifact-id
                  (c-backend-canonical-value
                   (select-keys plan [:kind :entrypoint :functions
                                      :instruction-summary :effect-summary])))
                 expected-input
                 (js-ts-backend-source-input-projection
                  authenticated-reference source-hash plan-hash)
                 comparison-record
                 (select-keys
                  (:current-runtime-development-comparison-record authenticated-reference)
                  [:artifact :source-id :stage2-plan-id :accepted-output-equivalent?
                   :status :comparison-boundary :revision-status :effects
                   :clojure-seed-boundary? :self-hosted?])
                 runtime-version (get-in manifest [:target :runtime-version])
                 input (:input manifest)
                 inferred-effects (get-in manifest [:effects :inferred] #{})
                 writes-stdout? (and (set? inferred-effects)
                                     (contains? inferred-effects :io/write))
                 required-top-level
                 (cond->
                  #{:artifact :schema-version :backend :profile :target :module :emits
                    :content-hashes :input :effects :capabilities :safety :host-globals
                    :numeric-representation :nullish-policy :exception-policy
                    :typescript-compiler :conformance :closed-plan-runtime
                    :manifest-hash :clojure-seed-boundary? :self-hosted?
                    :release-grade? :diagnostics :current-runtime-development?
                    :compiler-stage :stage2-compiler-driver-used?
                    :runtime-artifact-source :runtime-revision-status
                    :runtime-effects-status :current-runtime-development-comparison-record
                    :reader-selection}
                   (contains? (:reader-build authenticated-reference) :portable-api)
                   (conj :portable-api))
                 required-input
                 #{:source-content-hash :plan-assembly-invoked?
                   :source-declared-target :plan-assembly-artifact-hash
                   :expression-lowering-artifact-hash :runtime-rule-hash
                   :expression-lowering-semantic-hash
                   :expression-lowering-generic-bridge-residual?
                   :plan-assembly-generic-bridge-residual? :stage2-plan-hash
                   :requested-backend-target :plan-assembly-function
                   :expression-lowering-invoked? :runtime-artifact-hash
                   :expression-lowering-source-content-hash
                   :plan-assembly-semantic-hash :plan-assembly-source-content-hash
                   :target-eligibility :current-runtime-development?
                   :plan-emitter-source-rule-hash :runtime-owner-content-hash
                   :runtime-compatibility-content-hash :reader-selection}
                 required-input
                 (cond-> required-input
                   (contains? (:reader-build authenticated-reference) :portable-api)
                   (conj :portable-api))
                 digest? #(and (string? %)
                               (boolean (re-matches #"sha256:[0-9a-f]{64}" %)))
                 input-digests
                 [(:source-content-hash input)
                  (:plan-assembly-artifact-hash input)
                  (:expression-lowering-artifact-hash input)
                  (:runtime-rule-hash input)
                  (:expression-lowering-semantic-hash input)
                  (:stage2-plan-hash input)
                  (:runtime-artifact-hash input)
                  (:expression-lowering-source-content-hash input)
                  (:plan-assembly-semantic-hash input)
                  (:plan-assembly-source-content-hash input)
                  (:plan-emitter-source-rule-hash input)
                  (:runtime-owner-content-hash input)
                  (:runtime-compatibility-content-hash input)]
                 content-hashes (:content-hashes manifest)
                 manifest-hash-valid?
                 (and (digest? (:manifest-hash manifest))
                      (= (:manifest-hash manifest)
                         (str "sha256:"
                              (sha256-hex
                               (pr-str
                                (c-backend-canonical-value
                                 (update (dissoc manifest :manifest-hash)
                                         :closed-plan-runtime
                                         p15-s23-closed-runtime-target-semantic-record)))))))
                 effects (:effects manifest)
                 capabilities (:capabilities manifest)
                 stdout-authorized? (contains? (set capabilities) :io/stdout)
                 host-globals-valid?
                 (= (if writes-stdout?
                      [{:module "node:process" :symbol :stdout :effect :io/write
                        :capability :io/stdout :representation :uint8array-bytes}]
                      [])
                    (:host-globals manifest))]
             (and
              (= required-top-level (set (keys manifest)))
              (= #{:input :effects :capabilities :content-hashes
                   :closed-runtime-context}
                 (set (keys expected-context)))
              (= (:input expected-context) input)
              (= (:effect-summary plan) (:effects expected-context) (:effects manifest))
              (= (get-in plan [:module :capabilities]) (:capabilities expected-context) (:capabilities manifest))
              (= :safe (get-in plan [:module :safety]))
              (= (:content-hashes expected-context) (:content-hashes manifest))
              (= #{:schema :source-path :source-text :source-content-hash
                   :requested-target :plan-id :runtime-source-content-hash
                   :compatibility-source-content-hash}
                 (set (keys runtime-context)))
              (= :uniform/current-runtime-development-validation-context-v1
                 (:schema runtime-context))
              (= :js-ts (:requested-target runtime-context))
              (string? source-path)
              (= source-path (:source-path runtime-context))
              (string? source-text)
              (= (str "sha256:" (sha256-hex source-text)) source-hash)
              (= runtime-context
                 (current-runtime-development-target-context
                  authenticated-reference source-path source-text :js-ts))
              (= :uniform/current-source-runtime-development-packet
                 (:kind authenticated-reference))
              (= expected-input (:input manifest))
              (= required-input (set (keys input)))
              (every? digest? input-digests)
              (true? (:current-runtime-development? input))
              (true? (:expression-lowering-invoked? input))
              (true? (:expression-lowering-generic-bridge-residual? input))
              (= p15-s23-stage2-compiler-artifact-plan-assembly-function
                 (:plan-assembly-function input))
              (= (:expression-lowering-artifact-hash input)
                 (:plan-assembly-artifact-hash input))
              (= (:expression-lowering-source-content-hash input)
                 (:plan-assembly-source-content-hash input))
              (= (:expression-lowering-semantic-hash input)
                 (:plan-assembly-semantic-hash input))
              (true? (:plan-assembly-invoked? input))
              (true? (:plan-assembly-generic-bridge-residual? input))
              (= :js-ts (:requested-backend-target input))
              (= :accepted (get-in input [:target-eligibility :status]))
              (= :js-ts (get-in input [:target-eligibility :requested-target]))
              (= (:reader-selection input) (:reader-selection manifest))
              (= :r2 (get-in input [:reader-selection :reader-revision]))
              (= :js-ts (get-in input [:reader-selection :descriptor :target]))
              (reader-conditionals/node20-destination? (get-in input [:reader-selection :descriptor]))
              (= (true? (get-in input [:reader-selection :portable?]))
                 (contains? input :portable-api))
              (or (not (contains? input :portable-api))
                  (= :passed (get-in input [:portable-api :status])))
              (= :uniform/current-runtime-development-target-record
                 (:artifact target-record))
              (= (c-backend-canonical-value target-record)
                 (c-backend-canonical-value (:closed-plan-runtime manifest)))
              (= (c-backend-current-runtime-development-source-record runtime-rule)
                 (:runtime-artifact-source manifest))
              (= (or (:reader-build authenticated-reference) {})
                 (select-keys manifest (keys (or (:reader-build authenticated-reference) {}))))
              (= :p15-s23-stage2-plan-emitter (:compiler-stage manifest))
              (true? (:current-runtime-development? manifest))
              (false? (:stage2-compiler-driver-used? manifest))
              (= :development-unadmitted (:runtime-revision-status manifest))
              (= :not-checked (:runtime-effects-status manifest))
              (= comparison-record
                 (:current-runtime-development-comparison-record manifest))
              (= :uniform/js-ts-backend-manifest (:artifact manifest))
              (= 1 (:schema-version manifest))
              (= :uniform.backend/js-ts (:backend manifest))
              (= :hosted (:profile manifest))
              (string? runtime-version)
              (boolean (re-matches #"v20(?:\.[0-9]+){1,2}" runtime-version))
              (= {:runtime js-ts-backend-runtime
                  :runtime-version runtime-version
                  :ecmascript js-ts-backend-ecmascript
                  :module-format js-ts-backend-module-format}
                 (:target manifest))
              (= {:side-effects writes-stdout? :package-boundary :standalone}
                 (:module manifest))
              (= #{:javascript :typescript-declarations :source-map
                   :package-metadata :manifest :provenance}
                 (set (:emits manifest)))
              (= 6 (count (:emits manifest)))
              (= :accepted (get-in manifest [:input :target-eligibility :status]))
              (= :js-ts (get-in manifest [:input :target-eligibility :requested-target]))
              (= js-ts-backend-target (get-in manifest [:input :requested-backend-target]))
              (= #{:javascript :typescript-declarations :source-map :package-metadata}
                 (set (keys content-hashes)))
              (every? digest? (vals content-hashes))
              (= #{:declared :inferred :capabilities} (set (keys effects)))
              (set? (get-in effects [:declared]))
              (set? inferred-effects)
              (set? (get-in effects [:capabilities]))
              (set/subset? (get-in effects [:declared]) #{:io/write})
              (set/subset? inferred-effects #{:io/write})
              (set/subset? inferred-effects (get-in effects [:declared]))
              (set? capabilities)
              (set/subset? capabilities #{:io/stdout})
              (= capabilities (set (get-in effects [:capabilities])))
              (or (not writes-stdout?)
                  (and (contains? (get-in effects [:declared]) :io/write)
                       (contains? inferred-effects :io/write)
                       stdout-authorized?))
              host-globals-valid?
              (= {:mode :safe :unsafe-islands [] :status :preserved}
                 (:safety manifest))
              (true? (:clojure-seed-boundary? manifest))
              (false? (:self-hosted? manifest))
              (false? (:release-grade? manifest))
              (= [] (:diagnostics manifest))
              (= :no-host-nullish-inputs (:nullish-policy manifest))
              (= :no-host-exception-boundary-in-slice (:exception-policy manifest))
              (= {:available? false :required? false :reason :tsc-not-installed}
                 (:typescript-compiler manifest))
              (= {:node-check :passed :stage2-differential :passed
                  :stdout-byte-exact? true :source-map :partial
                  :source-map-coverage :source-unit-only
                  :per-form-origin-preserved? false :b6-conforming? false}
                 (:conformance manifest))
              (current-runtime-development-target-record-authentic?
               target-record runtime-context)
              (= :complete (get-in target-record [:closed-plan-validation :status]))
              (= 1 (get-in target-record [:invocation :invocation-count]))
              (= :complete (get-in target-record [:execution :status]))
              (true? (get-in target-record [:boundary :clojure-seed-boundary?]))
              (false? (get-in target-record [:boundary :self-hosted?]))
              (digest? (:record-hash target-record))
              manifest-hash-valid?)))
          (catch StackOverflowError _ false)
          (catch Exception _ false))]
    (when-not valid?
      (js-ts-backend-fail!
       "B6-MANIFEST"
       "JS/TS current-runtime-development manifest is incomplete or unauthenticated"
       source-path manifest
       {:missing-fact :authenticated-current-runtime-js-manifest}))
    :passed))

(defn js-ts-backend-run-node-process!
  [arguments source-path diagnostic-id message]
  (uniform.backend.js/run-node-process! #'js-ts-backend-fail! #'js-ts-backend-runtime arguments source-path diagnostic-id message))
