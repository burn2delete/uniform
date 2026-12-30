; Semantic decomposition of committed HEAD reader line 141626.
; Loaded into uniform.bootstrap; intentionally no ns form.

(clojure.core/defn
 semantic-late-js-ts-backend-source-artifact-packet
 [state]
 (clojure.core/let
  [{:keys [source-path source-text target output-path emit?]}
   state
   requested-reader-selection
   (when (and (string? source-text)
              (.contains ^String source-text "#?"))
     (reader-conditionals/with-request
      source-path target
      (fn []
        (read-source-form-records source-path source-text)
        (reader-conditionals/receipt-for source-path source-text))))
   _
   (when (and requested-reader-selection
              (not (reader-conditionals/node20-destination? (:descriptor requested-reader-selection))))
     (js-ts-backend-fail!
      "B6-TARGET"
      "R2 JS/TS destination must select Node 20"
      source-path requested-reader-selection
      {:requested-node-version
       (get-in requested-reader-selection [:descriptor :platforms :node])
       :missing-fact :node20-reader-destination}))
   node-version
   (js-ts-backend-node-version! source-path)
   raw-packet
   (if requested-reader-selection
     (reader-conditionals/with-request
      source-path target
      #(stage2-runtime-derived-packet
        source-path
        source-text
        target
        {:current-runtime-development? true
         :validate-plan!
         (fn [candidate-plan]
           (js-ts-backend-validate-plan! source-path candidate-plan))}))
     (stage2-runtime-derived-packet
      source-path
      source-text
      target
      {:validate-plan!
       (fn [candidate-plan]
         (js-ts-backend-validate-plan! source-path candidate-plan))}))
   current-runtime-development?
   (c-backend-current-runtime-development-packet? raw-packet)
   current-runtime-development-authenticated-reference
   (when current-runtime-development?
     (current-runtime-development-packet-authenticated-reference
      raw-packet
      {:source-path source-path
       :source-text source-text
       :source-content-hash (str "sha256:" (sha256-hex source-text))
       :requested-target target}))
   _
   (when (and requested-reader-selection
              (not current-runtime-development-authenticated-reference))
     (js-ts-backend-fail!
      "C14-INPUT"
      "JS/TS backend received an unauthenticated current Reader runtime packet"
      source-path raw-packet
      {:missing-fact :authenticated-current-reader-runtime-packet}))
   packet
   (or current-runtime-development-authenticated-reference raw-packet)
   reader-build
   (:reader-build packet)
   reader-selection
   (:reader-selection reader-build)
   _
   (when (and current-runtime-development?
              (not= (reader-conditionals/selection-key requested-reader-selection)
                    (reader-conditionals/selection-key reader-selection)))
     (js-ts-backend-fail!
      "C14-INPUT"
      "JS/TS backend current Reader selection differs from its authenticated request"
      source-path packet
      {:missing-fact :request-bound-reader-selection}))
   _
   (when (and current-runtime-development?
              (not (reader-conditionals/node20-destination? (:descriptor reader-selection))))
     (js-ts-backend-fail!
      "B6-TARGET"
      "R2 JS/TS destination must select Node 20"
      source-path packet
      {:requested-node-version
       (get-in reader-selection [:descriptor :platforms :node])
       :missing-fact :node20-reader-destination}))
   compiler-artifact-record
   (:stage2-compiler-artifact-record packet)
   _
   (when-not
    (if current-runtime-development?
      (and current-runtime-development-authenticated-reference
           (= compiler-artifact-record
              (:stage2-compiler-artifact-record
               current-runtime-development-authenticated-reference)))
      (p15-s23-stage2-compiler-artifact-record-authentic?
       compiler-artifact-record))
    (js-ts-backend-fail!
     "C14-INPUT"
     "JS/TS backend received inconsistent stage2 compiler artifact metadata"
     source-path
     compiler-artifact-record
     {:missing-fact :authenticated-stage2-compiler-artifact-record}))
   _
   (when-not
    (if current-runtime-development?
      current-runtime-development-authenticated-reference
      (p15-s23-closed-runtime-packet-authentic?
       packet
       (p15-s23-closed-runtime-packet-context source-path source-text target)))
    (js-ts-backend-fail!
     "C14-INPUT"
     "JS/TS backend received an unauthenticated closed runtime execution"
     source-path
     packet
     {:missing-fact :authenticated-closed-runtime-execution}))
   compiler-artifact-source-path
   (get-in packet [:provenance :actual-paths :stage2-expression-lowering-source])
   driver-record
   (when-not current-runtime-development?
     (:stage2-compiler-driver-record packet))
   current-runtime-development-comparison-record
   (when current-runtime-development?
     (:current-runtime-development-comparison-record packet))
   runtime-record
   (:stage2-runtime-execution-record packet)
   runtime-rule
   (:stage2-runtime-rule packet)
   driver-rule
   (when-not current-runtime-development?
     (:stage2-compiler-driver-rule packet))
   closed-plan-runtime
   (if current-runtime-development?
     (current-runtime-development-target-record-from-authenticated-packet packet)
     (p15-s23-closed-runtime-target-record packet))
   closed-runtime-context
   (if current-runtime-development?
     (current-runtime-development-target-context
      packet source-path source-text target)
     (p15-s23-closed-runtime-target-context packet))
   _
   (when-not
    (if current-runtime-development?
      (current-runtime-development-target-record-authentic?
       closed-plan-runtime closed-runtime-context)
      (p15-s23-closed-runtime-target-record-authentic?
       closed-plan-runtime closed-runtime-context))
    (js-ts-backend-fail!
     "C14-INPUT"
     "JS/TS backend received an unauthenticated closed runtime target record"
     source-path
     closed-plan-runtime
     {:missing-fact :authenticated-closed-runtime-target-record}))
   plan
   (:plan packet)
   _
   (when-not
    (if current-runtime-development?
      (and (= compiler-artifact-record
              (:stage2-compiler-artifact-record
               current-runtime-development-authenticated-reference))
           (= plan (:plan current-runtime-development-authenticated-reference)))
      (p15-s23-stage2-compiler-artifact-record-matches-plan?
       compiler-artifact-record plan))
    (js-ts-backend-fail!
     "C14-INPUT"
     "JS/TS backend received a stage2 compiler record that does not match its plan"
     source-path
     compiler-artifact-record
     {:missing-fact :authenticated-stage2-compiler-artifact-record}))
   _
   (when-not
    (= :safe (get-in plan [:module :safety]))
    (js-ts-backend-fail!
     "C14-PROFILE"
     "bounded JS/TS target does not lower unsafe modules"
     source-path
     plan
     {:observed-safety-mode (get-in plan [:module :safety]),
      :supported-safety-modes [:safe],
      :missing-fact :safe-js-ts-module}))
   _
   (when-not
    (c-backend-runtime-plan-supported? plan)
    (js-ts-backend-fail!
     "C14-UNSUPPORTED"
     "JS/TS backend cannot lower this stage2 instruction plan"
     source-path
     plan
     {:missing-fact :js-ts-lowering-rule, :fallback-status :rejected}))
   _
   (js-ts-backend-validate-plan! source-path plan)
   plan-hash
   (c4-artifact-id
    (c-backend-canonical-value
     (select-keys plan [:kind :entrypoint :functions :instruction-summary :effect-summary])))]
  (clojure.core/assoc
   state
   :node-version
   node-version
   :packet
   packet
   :compiler-artifact-record
   compiler-artifact-record
   :compiler-artifact-source-path
   compiler-artifact-source-path
   :driver-record
   driver-record
   :current-runtime-development?
   current-runtime-development?
   :current-runtime-development-authenticated-reference
   current-runtime-development-authenticated-reference
   :current-runtime-development-comparison-record
   current-runtime-development-comparison-record
   :reader-build
   reader-build
   :reader-selection
   reader-selection
   :runtime-record
   runtime-record
   :runtime-rule
   runtime-rule
   :driver-rule
   driver-rule
   :closed-plan-runtime
   closed-plan-runtime
   :closed-runtime-context
   closed-runtime-context
   :plan
   plan
   :plan-hash
   plan-hash)))
