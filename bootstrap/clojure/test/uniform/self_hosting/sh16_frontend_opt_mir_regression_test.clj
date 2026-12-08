(ns uniform.self-hosting.sh16-frontend-opt-mir-regression-test
  "Regression tests for Milestone 3B SH-16 / C13 module-level MIR optimization,
  post-pass verification (all 10 C13 diagnostic rules), and B3 LLVM + Clang
  consumption of verified optimized MIR."
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler-probe :as probe]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support])
  (:import [java.nio.file Files]))

(def ^:private c9-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(def ^:private c10-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(def ^:private c11-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/compiler/c11_mir_specification.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(def ^:private c13-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(def ^:private b3-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(defn- invoke-c9 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh16-regression-c9 :compiler-artifact-plan? true}
   @c9-plan function arguments))

(defn- invoke-c10 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh16-regression-c10 :compiler-artifact-plan? true}
   @c10-plan function arguments))

(defn- invoke-c11 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh16-regression-c11 :compiler-artifact-plan? true}
   @c11-plan function arguments))

(defn- invoke-c13 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh16-regression-c13 :compiler-artifact-plan? true}
   @c13-plan function arguments))

(defn- invoke-b3 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh16-regression-b3 :compiler-artifact-plan? true}
   @b3-plan function arguments))

(defn- current-c11-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh16-opt-mir-regression"
                           (make-array java.nio.file.attribute.FileAttribute 0)))
        source-file (java.io.File. temp-dir virtual-name)
        _ (spit source-file source-text :encoding "UTF-8")
        source-path (.getCanonicalPath source-file)
        reader-path (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        syntax-path (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        invocation {:reader-source-path reader-path
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection
                    {:schema :uniform/sh04-development-syntax-selection-v1
                     :source-path syntax-path}
                    :macro-source-mode :development-current}]
    (try
      (let [c5 (bootstrap/compiler-c5-resolution-source-artifact
                source-path source-text
                {:artifact :uniform/sh06-module-inputs
                 :schema-version 1
                 :module-artifacts []}
                reader-path invocation)
            artifact (bootstrap/sh07-core-from-resolution-artifact c5 invocation)
            report (bootstrap/sh07-core-artifact-verification artifact invocation)
            coordinator (kernel-support/coordinator-verification artifact report)
            context (kernel-support/b47-context artifact report coordinator)
            request {:canonical-core-artifact (:canonical-core-artifact context)
                     :b47-context context
                     :coordinator-verification coordinator}
            typed (kernel-support/invoke-c7 'sh08-function-type-core-artifact [request])
            verification (kernel-support/invoke-c7 'sh08-verify-function-type-result
                                                   [request typed])
            binding (kernel-support/seal-binding request typed verification)
            effected (kernel-support/leaf 'build-body-effect-result
                                          typed verification binding)
            effect-ver (kernel-support/leaf 'verify-body-effect-result
                                            typed verification binding effected)
            owned (invoke-c9 'sh10-build-module-ownership-result [effected effect-ver])
            own-ver (invoke-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
            safety (invoke-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
            safety-ver (invoke-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
            mir (invoke-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
            mir-ver (invoke-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])]
        {:mir mir
         :mir-verification mir-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private opt-mir-source
  (str
   "(ns uniform.sh16-opt-mir-regression\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [inspect-with-dead-pure]))\n\n"
   "(defn inspect-with-dead-pure ^CompilerDatum [^CompilerDatum value ^CompilerDatum k]\n"
   "  (let [pair (native-first-datum [[value k]])\n"
   "        head (native-vector-datum pair 0)\n"
   "        half (nonnegative-integer-quotient (native-collection-count pair) 2)\n"
   "        scaled (exact-integer-multiply half 2)]\n"
   "    (do 42\n"
   "      (if (= scaled 2)\n"
   "        (if (= :map (native-value-kind head))\n"
   "          (native-data-map-assoc [head k value])\n"
   "          (native-first-datum [{}]))\n"
   "        (native-first-datum [{}])))))\n"))

(def ^:private baseline-mir-products
  (delay
    (current-c11-products "sh16-accepted.uform" opt-mir-source)))

(defn- build-args []
  (let [{:keys [mir mir-verification]} @baseline-mir-products]
    [mir mir-verification]))

(deftest sh16-module-opt-mir-eliminates-dead-pure-retains-checks-and-feeds-b3-clang
  (let [[mir mir-ver :as args] (build-args)
        opt (invoke-c13 'sh16-optimize-module-mir-result args)
        opt-ver (invoke-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
        summary (:optimization-summary opt)
        llvm (invoke-b3 'b3-build-module-llvm-result [opt opt-ver])
        llvm-ver (invoke-b3 'b3-verify-module-llvm-result [opt opt-ver llvm])]
    (is (= :accepted (:status opt)) (pr-str (:diagnostics opt)))
    (is (= :uniform/sh16-authenticated-module-optimized-mir-template (:artifact opt)))
    (is (= :passed (:status opt-ver)) (pr-str (:diagnostics opt-ver)))
    (is (= :uniform/sh16-authenticated-module-optimized-mir-verification (:artifact opt-ver)))
    ;; Proves real non-noop optimization eliminated dead pure instruction(s)
    (is (pos? (:eliminated-pure-instruction-count summary)))
    (is (< (:optimized-instruction-count summary) (:original-instruction-count summary)))
    ;; Preserves every runtime check
    (is (zero? (:elided-runtime-check-count summary)))
    (is (= (get-in mir [:mir-summary :runtime-check-op-count])
           (:retained-runtime-check-count summary)))
    (is (pos? (:retained-runtime-check-count summary)))
    (is (= :all-runtime-checks-retained (get-in opt [:residual-check-report :status])))
    (is (seq (:decision-log opt)))
    (is (= :uniform/c13-invalidation-ledger (get-in opt [:invalidation-ledger :artifact])))
    ;; Feeds directly into B3 LLVM + Clang verification
    (is (= :accepted (:status llvm)) (pr-str (:diagnostics llvm)))
    (is (= :passed (:status llvm-ver)) (pr-str (:diagnostics llvm-ver)))
    (is (= :passed (:status (probe/verify-llvm-ir-with-clang! llvm))))))

(deftest sh16-module-opt-mir-enforces-all-ten-c13-diagnostic-rules
  (let [[mir mir-ver :as args] (build-args)
        opt (invoke-c13 'sh16-optimize-module-mir-result args)
        rt-cid (first (keys (:runtime-check-table mir)))
        fn-id (first (:function-order mir))
        entry-id (get-in mir [:functions fn-id :entry])
        verify-rule (fn [cand]
                      (-> (invoke-c13 'sh16-verify-module-mir-result [mir mir-ver cand])
                          :diagnostics
                          first
                          :rule))]
    (testing "C13-CONTRACT: untrusted upstream MIR or malformed candidate envelope"
      (let [bad-build (invoke-c13 'sh16-optimize-module-mir-result [(assoc mir :status :rejected) mir-ver])]
        (is (= :rejected (:status bad-build)))
        (is (= "C13-CONTRACT" (get-in bad-build [:diagnostics 0 :rule]))))
      (is (= "C13-CONTRACT" (verify-rule (dissoc opt :pass-contracts)))))

    (testing "C13-NONDETERMINISM: altered pass order or non-deterministic flag"
      (is (= "C13-NONDETERMINISM" (verify-rule (assoc opt :pass-order [:unknown-pass]))))
      (is (= "C13-NONDETERMINISM" (verify-rule (assoc-in opt [:determinism-record :deterministic?] false)))))

    (testing "C13-INVALIDATE: malformed or missing invalidation ledger"
      (is (= "C13-INVALIDATE" (verify-rule (assoc opt :invalidation-ledger {:artifact :wrong})))))

    (testing "C13-PRESERVE: tampered module/source-map/type-table/ownership-table"
      (is (= "C13-PRESERVE" (verify-rule (assoc-in opt [:optimized-mir :source-map] {})))))

    (testing "C13-DOMAIN: altered domain anchors"
      (is (= "C13-DOMAIN" (verify-rule (assoc-in opt [:optimized-mir :domain-anchors] [:tampered])))))

    (testing "C13-SAFETY: tampered safety table or instruction safety outcome"
      (is (= "C13-SAFETY" (verify-rule (assoc-in opt [:optimized-mir :safety-table] {}))))
      (is (= "C13-SAFETY" (verify-rule (assoc-in opt [:optimized-mir :functions fn-id :blocks entry-id :instructions 0 :facts :safety-outcome] :tampered)))))

    (testing "C13-CHECK-ELISION: elided or missing runtime check"
      (when rt-cid
        (is (= "C13-CHECK-ELISION"
               (verify-rule (update-in opt [:residual-check-report :retained-runtime-checks] dissoc rt-cid)))))
      (is (= "C13-CHECK-ELISION"
             (verify-rule (assoc-in opt [:residual-check-report :elided-runtime-checks] [rt-cid])))))

    (testing "C13-EFFECT: effectful instruction marked as eliminated"
      (is (= "C13-EFFECT"
             (verify-rule (update opt :eliminated-operations
                                  conj {:fn-id fn-id :block-id entry-id :op-id [:op :bad]
                                        :opcode :local :core-node-id "bad" :effects #{:memory/allocate}
                                        :proof {:uses 0 :effects #{} :safety-outcome :proven-safe}})))))

    (testing "C13-PROOF: non-pure opcode or missing DCE proof in eliminated list"
      (is (= "C13-PROOF"
             (verify-rule (update opt :eliminated-operations
                                  conj {:fn-id fn-id :block-id entry-id :op-id [:op :bad]
                                        :opcode :call :core-node-id "bad" :effects #{}
                                        :proof {:uses 0 :effects #{} :safety-outcome :proven-safe}})))))

    (testing "C13-VERIFY: subtle substitution caught by exact optimization parity"
      (is (= "C13-VERIFY"
             (verify-rule (assoc opt :output-mir-id [:opt-mir :tampered (:source-core mir)])))))))
