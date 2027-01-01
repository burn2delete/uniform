

(defn js-ts-backend-file-artifact
  ([path] (js-ts-backend-file-artifact path {}))
  ([path options]
   (js-ts-backend-source-artifact
    path (read-uniform-source-text path) options)))

;; ---------------------------------------------------------------------------
;; Hosted JVM target (Java 21 class files and modular executable JAR)
;;
;; This is an opt-in target over the same authenticated stage2 packet as the
;; runtime-derived C and Node targets.  The generated Java executes the closed
;; scalar/control-flow plan; it does not embed stage2 stdout.  javac remains an
;; external target tool and the compiler remains inside the Clojure seed
;; boundary, so this slice deliberately does not claim full B5 conformance.

(def jvm-backend-target :jvm)
(def jvm-backend-target-release 21)
(def jvm-backend-required-classfile-major 65)
(def jvm-backend-module-name "uniform.stage")
(def jvm-backend-main-class "uniform.stage2.Program")
(def ^:dynamic *jvm-backend-javac-command* "javac")
(def ^:dynamic *jvm-backend-java-command* "java")

(defn jvm-backend-fail!
  [id message source-path subject extra]
  (fail! id message
         (merge {:severity :error
                 :stage :jvm-backend-lowering
                 :diagnostic-family
                 (cond
                   (str/starts-with? id "B5") :b5-jvm-backend
                   (str/starts-with? id "B13") :b13-artifact-emission
                   (str/starts-with? id "B14") :b14-backend-conformance
                   :else :c14-target-lowering)
                 :backend :uniform.backend/jvm
                 :target jvm-backend-target
                 :source-span (or (:source-span subject)
                                  (source-span source-path 0))
                 :primary {:span (or (:source-span subject)
                                     (source-span source-path 0))}
                 :fallback-status :rejected
                 :remediation
                 "Use --target jvm --lowering runtime-derived with the closed Java 21 hosted subset."}
                extra)))

(defn jvm-backend-validate-plan!
  [source-path plan]
  (when-let [version (get-in (reader-conditionals/destination-for source-path)
                             [:platforms :jvm])]
    (when-not (reader-conditionals/supports-release? version jvm-backend-target-release)
      (jvm-backend-fail!
       "B5-TARGET" "The modular JAR requires a Java 21 or newer destination."
       source-path plan
       {:requested-jvm-version version
        :minimum-jvm-version jvm-backend-target-release
        :missing-fact :compatible-classfile-version})))
  (uniform.backend.jvm/validate-plan! #'c-backend-validate-runtime-plan! #'jvm-backend-fail! jvm-backend-target source-path plan))

(defn- jvm-backend-current-runtime-development-packet-valid?
  [packet trusted-plan]
  (let [packet-plan (:plan packet)
        compiler-record (:stage2-compiler-artifact-record packet)
        plan-compiler (get-in packet [:plan :compiler])
        runtime-record (:stage2-runtime-execution-record packet)
        comparison-record
        (:current-runtime-development-comparison-record packet)]
    (and (= :uniform/current-source-runtime-development-packet (:kind packet))
         (= :complete (:status packet))
         (= :jvm (:requested-target packet))
         (= {:status :accepted
             :source-declared-target :jvm
             :requested-target :jvm
             :selection :source-and-request-agree}
            (:target-eligibility packet))
         (= (:plan-id trusted-plan) (:plan-id packet-plan))
         (= (:plan-id packet-plan) (:plan-id runtime-record))
         (= :complete (:status runtime-record))
         (= :complete (:status comparison-record))
         (= (:plan-id packet-plan) (:stage2-plan-id comparison-record))
         (true? (:stage2-runtime-executed? comparison-record))
         (true? (:accepted-output-equivalent? comparison-record))
         (= (:reference-output packet) (:stdout runtime-record))
         (= (:reference-output packet)
            (:current-runtime-output comparison-record))
         (= (:reference-output packet)
            (:stage0-reference-output comparison-record))
         (= (:artifact-hash compiler-record)
            (:expression-lowering-artifact-hash plan-compiler))
         (= (:source-content-hash compiler-record)
            (:expression-lowering-source-content-hash plan-compiler))
         (= (:semantic-hash compiler-record)
            (:expression-lowering-semantic-hash plan-compiler)))))

(defn- jvm-backend-validate-current-runtime-development-packet!
  [source-path packet authenticated-reference trusted-plan]
  (when-not (and
             (= :passed (:status (p15-s23-trusted-carrier-validation
                                  packet :default-only)))
             (= :passed (:status (p15-s23-trusted-carrier-validation
                                  authenticated-reference :default-only)))
             (= :passed (:status (p15-s23-trusted-carrier-validation
                                  trusted-plan :default-only))))
    (jvm-backend-fail!
     "C14-INPUT" "JVM backend received an unauthenticated stage2 packet"
     source-path nil {:missing-fact :authenticated-target-neutral-stage2-packet}))
  (when-not (and
             (= (c-backend-canonical-value packet)
                (c-backend-canonical-value authenticated-reference))
             (= (:plan-id (:plan authenticated-reference))
                (:plan-id trusted-plan))
             (jvm-backend-current-runtime-development-packet-valid?
              authenticated-reference trusted-plan))
    (jvm-backend-fail!
     "C14-INPUT" "JVM backend received an unauthenticated stage2 packet"
     source-path (:plan packet)
     {:observed-packet-kind (:kind packet)
      :observed-packet-status (:status packet)
      :observed-plan-id (get-in packet [:plan :plan-id])
      :expected-plan-id (:plan-id trusted-plan)
      :missing-fact :authenticated-target-neutral-stage2-packet}))
  :passed)

(defn jvm-backend-validate-packet!
  [source-path packet trusted-emitter-rule trusted-driver-rule
   trusted-runtime-rule trusted-plan packet-context]
  (when-not (= :passed (:status (p15-s23-trusted-carrier-validation
                                 packet :default-only)))
    (jvm-backend-fail!
     "C14-INPUT" "JVM backend received an unauthenticated stage2 packet"
     source-path nil {:missing-fact :authenticated-target-neutral-stage2-packet}))
  (let [current-runtime-development?
        (c-backend-current-runtime-development-packet? packet)
        valid?
        (if current-runtime-development?
          (let [authenticated-reference
                (current-runtime-development-packet-authenticated-reference
                 packet packet-context)]
            (and authenticated-reference
                 (try
                   (= :passed
                      (jvm-backend-validate-current-runtime-development-packet!
                       source-path packet authenticated-reference trusted-plan))
                   (catch clojure.lang.ExceptionInfo _ false))))
          (let [emitter-hash (get-in packet
                                     [:stage2-plan-emitter-rule :source-rule-hash])
                packet-plan (:plan packet)
                compiler-record (:stage2-compiler-artifact-record packet)
                plan-compiler (get-in packet [:plan :compiler])
                runtime-record (:stage2-runtime-execution-record packet)
                driver-hash (get-in packet
                                    [:stage2-compiler-driver-rule :driver-rule-hash])
                runtime-hash (get-in packet
                                     [:stage2-runtime-rule :runtime-rule-hash])
                runtime-artifact-hash
                (get-in packet [:stage2-runtime-rule :runtime-artifact-hash])
                driver-plan
                (:stage2-plan (:stage2-compiler-driver-record packet))
                driver-record (:stage2-compiler-driver-record packet)
                shape-keys [:kind :entrypoint :functions :binding-table
                            :instruction-summary :effect-summary]]
            (and (= :uniform/target-neutral-stage2-runtime-packet (:kind packet))
                 (= :complete (:status packet))
                 (= :jvm (:requested-target packet))
                 (= {:status :accepted
                     :source-declared-target :jvm
                     :requested-target :jvm
                     :selection :source-and-request-agree}
                    (:target-eligibility packet))
                 (= (c-backend-canonical-value
                     (select-keys trusted-plan shape-keys))
                    (c-backend-canonical-value
                     (select-keys packet-plan shape-keys)))
                 (= (c-backend-canonical-value
                     (select-keys trusted-plan shape-keys))
                    (c-backend-canonical-value
                     (select-keys driver-plan shape-keys)))
                 (= (:plan-id trusted-plan) (:plan-id packet-plan))
                 (= (:plan-id driver-plan) (:plan-id runtime-record))
                 (= :complete (:status runtime-record))
                 (= :complete (:status driver-record))
                 (true? (:accepted-output-equivalent? driver-record))
                 (= (:reference-output packet) (:stdout runtime-record))
                 (= (:source-rule-hash trusted-emitter-rule) emitter-hash)
                 (= (:driver-rule-hash trusted-driver-rule) driver-hash)
                 (= (:runtime-rule-hash trusted-runtime-rule) runtime-hash)
                 (= (:runtime-artifact-hash trusted-runtime-rule)
                    runtime-artifact-hash)
                 (p15-s23-stage2-compiler-artifact-record-authentic?
                  compiler-record)
                 (p15-s23-stage2-compiler-artifact-record-matches-plan?
                  compiler-record packet-plan)
                 (= (:artifact-hash compiler-record)
                    (:expression-lowering-artifact-hash plan-compiler))
                 (= (:source-content-hash compiler-record)
                    (:expression-lowering-source-content-hash plan-compiler))
                 (= (:semantic-hash compiler-record)
                    (:expression-lowering-semantic-hash plan-compiler))
                 (p15-s23-closed-runtime-packet-authentic?
                  packet packet-context))))]
    (when-not valid?
      (let [packet-plan (:plan packet)]
      (jvm-backend-fail!
       "C14-INPUT" "JVM backend received an unauthenticated stage2 packet"
       source-path packet-plan
       {:observed-packet-kind (:kind packet)
        :observed-packet-status (:status packet)
        :observed-plan-id (:plan-id packet-plan)
        :expected-plan-id (:plan-id trusted-plan)
        :missing-fact :authenticated-target-neutral-stage2-packet}))))
  :passed)

(defn jvm-backend-byte-array-source
  [name bytes indent]
  (uniform.backend.jvm/byte-array-source name bytes indent))

(defn jvm-backend-value-declaration
  [instruction counter indent]
  (uniform.backend.jvm/value-declaration #'jvm-backend-byte-array-source #'c-backend-runtime-bytes instruction counter indent))

(defn jvm-backend-write-source
  [descriptor indent]
  (uniform.backend.jvm/write-source descriptor indent))

(defn jvm-backend-test-source
  [instruction env]
  (uniform.backend.jvm/test-source instruction env))

(declare jvm-backend-value-source)
(declare jvm-backend-instruction-source)
