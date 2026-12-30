; Semantic decomposition of committed HEAD reader line 141626.
; Loaded into uniform.bootstrap; intentionally no ns form.

(clojure.core/defn
 semantic-late-js-ts-backend-source-artifact-manifest
 [state]
 (clojure.core/let
  [{:keys
    [source-path
     source-text
     target
     output-path
     emit?
     node-version
     packet
     compiler-artifact-record
     compiler-artifact-source-path
     driver-record
     runtime-record
     runtime-rule
     driver-rule
     closed-plan-runtime
     closed-runtime-context
     plan
     plan-hash
     javascript
     writes-stdout?
     source-map
     package-metadata
     js-hash
     declaration-hash
     source-map-hash
     package-hash
     source-hash
     expected-output
     expected-bytes
     current-runtime-development-authenticated-reference
     temp-directory
     temp-module
     execution]}
   state
   current-runtime-development?
   (c-backend-current-runtime-development-packet? packet)
   manifest-input
   (cond->
    {:host-globals
    (if
     writes-stdout?
     [{:module "node:process",
       :symbol :stdout,
       :effect :io/write,
       :capability :io/stdout,
       :representation :uint8array-bytes}]
     []),
    :release-grade? false,
    :capabilities (get-in plan [:module :capabilities]),
    :typescript-compiler {:available? false, :required? false, :reason :tsc-not-installed},
    :diagnostics [],
    :closed-plan-runtime closed-plan-runtime,
    :conformance
    {:node-check :passed,
     :stage2-differential :passed,
     :stdout-byte-exact? true,
     :source-map :partial,
     :source-map-coverage :source-unit-only,
     :per-form-origin-preserved? false,
     :b6-conforming? false},
    :exception-policy :no-host-exception-boundary-in-slice,
    :emits
    [:javascript :typescript-declarations :source-map :package-metadata :manifest :provenance],
    :schema-version 1,
    :content-hashes
    {:javascript js-hash,
     :typescript-declarations declaration-hash,
     :source-map source-map-hash,
     :package-metadata package-hash},
    :self-hosted? false,
    :module {:side-effects writes-stdout?, :package-boundary :standalone},
    :effects (:effect-summary plan),
    :safety {:mode (get-in plan [:module :safety]), :unsafe-islands [], :status :preserved},
    :numeric-representation
    {:mode :hosted-scalar-spelling, :bytes :utf8, :lossy-number-lowering? false},
    :artifact :uniform/js-ts-backend-manifest,
    :input (js-ts-backend-source-input-projection packet source-hash plan-hash),
    :target
    {:runtime js-ts-backend-runtime,
     :runtime-version node-version,
     :ecmascript js-ts-backend-ecmascript,
     :module-format js-ts-backend-module-format},
    :backend :uniform.backend/js-ts,
    :profile :hosted,
    :nullish-policy :no-host-nullish-inputs,
    :clojure-seed-boundary? true}
    current-runtime-development?
    (assoc :current-runtime-development? true
           :compiler-stage :p15-s23-stage2-plan-emitter
           :stage2-compiler-driver-used? false
           :runtime-artifact-source
           (c-backend-current-runtime-development-source-record runtime-rule)
           :runtime-revision-status :development-unadmitted
           :runtime-effects-status :not-checked
           :current-runtime-development-comparison-record
           (select-keys
            (:current-runtime-development-comparison-record packet)
            [:artifact :source-id :stage2-plan-id :accepted-output-equivalent?
             :status :comparison-boundary :revision-status :effects
             :clojure-seed-boundary? :self-hosted?])))
   manifest-input (merge manifest-input (or (:reader-build packet) {}))
   manifest-hash
   (str
    "sha256:"
    (sha256-hex
     (pr-str
      (c-backend-canonical-value
       (update
        manifest-input
        :closed-plan-runtime
        p15-s23-closed-runtime-target-semantic-record)))))
   manifest
   (assoc manifest-input :manifest-hash manifest-hash)
   validation-context
   {:input (:input manifest-input)
    :effects (:effects manifest-input)
    :capabilities (:capabilities manifest-input)
    :content-hashes (:content-hashes manifest-input)
    :closed-runtime-context closed-runtime-context}
   _
   (if current-runtime-development?
     (js-ts-backend-validate-current-runtime-development-manifest!
      source-path manifest validation-context
      current-runtime-development-authenticated-reference)
     (js-ts-backend-validate-manifest!
      source-path manifest closed-runtime-context))]
  (clojure.core/assoc
   state
   :manifest-input
   manifest-input
   :manifest-hash
   manifest-hash
   :manifest
   manifest
   :validation-context
   validation-context)))
