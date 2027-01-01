; Semantic decomposition of committed HEAD reader line 140134.
; Loaded into uniform.bootstrap; intentionally no ns form.

(clojure.core/defn
 semantic-late-c-backend-source-artifact-provenance
 [state]
 (clojure.core/let
  [{:keys
    [source-path
     source-text
     target
     dialect
     emit-dir
     compile?
     lowering-mode
     runtime-derived?
     executable-path
     c-source-path
     manifest-path
     source-map-path
     provenance-path
     shared-packet
     macro-artifact
     module
     stage2-rule
     stage2-compiler-artifact-record
     stage2-compiler-artifact-source-path
     stage2-runtime-rule
     stage2-driver-rule
     plan
     stage2-driver-run
     stage2-runtime-execution
     closed-plan-validation
     closed-plan-execution
     closed-plan-invocation
     closed-plan-target-record
     clojure-stage0-output
     stdout
     c-source
     source-hash
     plan-input
     plan-hash
     stage2-runtime-execution-record
     c-source-hash
     output-hash
     source-map
     source-map-hash
     manifest-input
     manifest-hash]}
   state
   current-runtime-development?
   (c-backend-current-runtime-development-packet? shared-packet)
   provenance
   (cond->
    {:source-map-hash source-map-hash,
     :schema-version "uniform.c.provenance/v1",
     :oracle
     (when
      runtime-derived?
      {:runtime-engine (:runtime-engine stage2-runtime-rule),
       :runtime-artifact-generic-bridge-residual?
       (:runtime-artifact-generic-bridge-residual? stage2-runtime-rule),
       :runtime-artifact-host-runner :uniform-stage2-runtime-artifact-host-runner,
       :purpose :parity-only,
       :runtime-kernel-rule-hash (:runtime-kernel-rule-hash stage2-runtime-rule),
       :compiler-driver-rule-hash (:driver-rule-hash stage2-driver-rule),
       :runtime-rule-hash (:runtime-rule-hash stage2-runtime-rule),
       :compiler-driver-engine (:driver-engine stage2-driver-rule),
       :clojure-instruction-runner-comparison
       {:boundary :comparison-only, :authoritative-runtime? false},
       :kind :uniform-stage2-runtime-execution,
       :runtime-artifact-println-two-function
       (:runtime-artifact-println-two-function stage2-runtime-rule),
       :runtime-artifact-concat-function (:runtime-artifact-concat-function stage2-runtime-rule),
       :authoritative-runtime? false,
       :runtime-artifact-hash (:runtime-artifact-hash stage2-runtime-rule),
       :runtime-artifact-println-over-two-boundary
       (:runtime-artifact-println-over-two-boundary stage2-runtime-rule),
       :runtime-artifact-function (:runtime-artifact-function stage2-runtime-rule),
       :runtime-artifact-println-function (:runtime-artifact-println-function stage2-runtime-rule),
       :runtime-kernel-engine (:runtime-kernel-engine stage2-runtime-rule)}),
     :source
     {:path source-path,
      :extension (uniform-source-extension source-path),
      :kind (uniform-source-kind source-path),
      :sha256 source-hash},
     :self-hosted? false,
     :manifest-hash manifest-hash,
     :stage2-compiler-driver-record
     (when
      runtime-derived?
      {:artifact :uniform/p15-s23-stage2-compiler-driver-run-record,
       :driver-engine (:driver-engine stage2-driver-rule),
       :driver-rule-hash (:driver-rule-hash stage2-driver-rule),
       :plan-id plan-hash,
       :runtime-execution-status
       (get-in stage2-driver-run [:stage2-runtime-execution-record :status]),
       :accepted-output-equivalent? (:accepted-output-equivalent? stage2-driver-run),
       :status (:status stage2-driver-run)}),
     :runtime :hosted-libc-stdout,
     :kind :uniform/c-backend-provenance,
     :compiler {:owner :clojure-bootstrap, :stage :stage0, :plan-hash plan-hash},
     :final-release? false,
     :target {:backend :c, :dialect dialect, :target target},
     :stage2-runtime-execution-record
     (when
      runtime-derived?
      {:artifact (if current-runtime-development?
                   :uniform/current-runtime-development-execution-record
                   :uniform/p15-s23-stage2-runtime-execution-record),
       :runtime-engine (:runtime-engine stage2-runtime-rule),
       :plan-id (:plan-id stage2-runtime-execution-record),
       :stdout-hash output-hash,
       :status (:status stage2-runtime-execution-record)}),
     :clojure-seed-boundary? true}
    runtime-derived?
    (assoc
     :compiler-stage
     :p15-s23-stage2-compiler-driver
     :expression-lowering-artifact
     (dissoc stage2-compiler-artifact-record :source-path)
     :compiler-engine
     (:driver-engine stage2-driver-rule)
     :plan-emitter-stage
     :p15-s23-stage2-plan-emitter
     :plan-emitter-engine
     (get-in plan [:compiler :rule-engine])
     :compiler-source-rule-hash
     (:source-rule-hash stage2-rule)
     :compiler-driver-rule-hash
     (:driver-rule-hash stage2-driver-rule)
     :compiler-driver-rule-source
     (:driver-rule-source stage2-driver-rule)
     :stage2-compiler-driver-used?
     true
     :runtime-engine
     (:runtime-engine stage2-runtime-rule)
     :runtime-kernel-engine
     (:runtime-kernel-engine stage2-runtime-rule)
     :runtime-rule-hash
     (:runtime-rule-hash stage2-runtime-rule)
     :runtime-kernel-rule-hash
     (:runtime-kernel-rule-hash stage2-runtime-rule)
     :runtime-artifact-hash
     (:runtime-artifact-hash stage2-runtime-rule)
     :runtime-artifact-function
     (:runtime-artifact-function stage2-runtime-rule)
     :runtime-artifact-concat-function
     (:runtime-artifact-concat-function stage2-runtime-rule)
     :runtime-artifact-println-function
     (:runtime-artifact-println-function stage2-runtime-rule)
     :runtime-artifact-println-two-function
     (:runtime-artifact-println-two-function stage2-runtime-rule)
     :runtime-artifact-closed-plan-function
     (:runtime-artifact-closed-plan-function stage2-runtime-rule)
     :runtime-artifact-closed-plan-function-hash
     (:runtime-artifact-closed-plan-function-hash stage2-runtime-rule)
     :closed-plan-validation-record
     closed-plan-validation
     :closed-plan-execution-record
     closed-plan-execution
     :closed-plan-invocation-record
     closed-plan-invocation
     :closed-plan-runtime-target-record
     closed-plan-target-record
     :runtime-artifact-println-over-two-boundary
     (:runtime-artifact-println-over-two-boundary stage2-runtime-rule)
     :runtime-artifact-effects
     (:runtime-artifact-effects stage2-runtime-rule)
     :runtime-artifact-capabilities
     (:runtime-artifact-capabilities stage2-runtime-rule)
     :runtime-artifact-generic-bridge-residual?
     (:runtime-artifact-generic-bridge-residual? stage2-runtime-rule)
     :runtime-artifact-source
     {:kind :uniform-source,
      :sha256 (:runtime-artifact-source-content-hash stage2-runtime-rule),
      :artifact-hash (:runtime-artifact-hash stage2-runtime-rule),
      :function (:runtime-artifact-function stage2-runtime-rule),
      :concat-function (:runtime-artifact-concat-function stage2-runtime-rule),
      :println-function (:runtime-artifact-println-function stage2-runtime-rule),
      :println-two-function (:runtime-artifact-println-two-function stage2-runtime-rule),
      :println-over-two-boundary (:runtime-artifact-println-over-two-boundary stage2-runtime-rule)}
     :runtime-artifact-host-runner
     :uniform-stage2-runtime-artifact-host-runner
     :runtime-rule-source
     (:runtime-rule-source stage2-runtime-rule)
     :compiler
     {:owner :clojure-bootstrap,
      :stage :stage2,
      :compiler-stage :p15-s23-stage2-compiler-driver,
      :plan-hash plan-hash,
      :source-rule-hash (:source-rule-hash stage2-rule),
      :compiler-driver-rule-hash (:driver-rule-hash stage2-driver-rule),
      :runtime-engine (:runtime-engine stage2-runtime-rule),
      :runtime-rule-hash (:runtime-rule-hash stage2-runtime-rule)}))
   provenance
   (if current-runtime-development?
     (-> provenance
         (dissoc :stage2-compiler-driver-record
                 :compiler-driver-rule-hash
                 :compiler-driver-rule-source)
         (assoc :oracle
                {:runtime-engine (:runtime-engine stage2-runtime-rule)
                 :runtime-artifact-source
                 (c-backend-current-runtime-development-source-record stage2-runtime-rule)
                 :runtime-artifact-host-runner
                 :uniform-current-runtime-development-host-runner
                 :purpose :development-output-equivalence
                 :runtime-kernel-rule-hash
                 (:runtime-kernel-rule-hash stage2-runtime-rule)
                 :runtime-rule-hash (:runtime-rule-hash stage2-runtime-rule)
                 :clojure-instruction-runner-comparison
                 {:boundary :comparison-only :authoritative-runtime? false}
                 :kind :uniform/current-runtime-development-execution
                 :authoritative-runtime? false
                 :runtime-artifact-hash (:runtime-artifact-hash stage2-runtime-rule)
                 :revision-status :development-unadmitted
                 :effects :not-checked
                 :clojure-seed-boundary? true
                 :self-hosted? false}
                :compiler-stage :p15-s23-stage2-plan-emitter
                :compiler-engine (get-in plan [:compiler :rule-engine])
                :stage2-compiler-driver-used? false
                :current-runtime-development-comparison-record stage2-driver-run
                :runtime-artifact-source
                (c-backend-current-runtime-development-source-record stage2-runtime-rule)
                :runtime-artifact-host-runner
                :uniform-current-runtime-development-host-runner
                :compiler
                (-> (:compiler provenance)
                    (dissoc :compiler-driver-rule-hash)
                    (assoc :compiler-stage :p15-s23-stage2-plan-emitter
                           :plan-emitter-engine (get-in plan [:compiler :rule-engine])))
                :current-runtime-development? true
                :runtime-artifact-helper-owner :p15-compatibility-facade
                :runtime-artifact-helpers-invoked-by-evaluator? false
                :revision-status :development-unadmitted
                :effects :not-checked))
     provenance)
   provenance
   (merge provenance
          (or (:reader-build shared-packet)
              (select-keys plan [:reader-selection :portable-api])))
   provenance-hash
   (str
    "sha256:"
    (sha256-hex
     (pr-str
      (c-backend-canonical-value
       (update
        (dissoc provenance :source)
        :closed-plan-runtime-target-record
        p15-s23-closed-runtime-target-semantic-record)))))]
  (clojure.core/assoc state :provenance provenance :provenance-hash provenance-hash)))
