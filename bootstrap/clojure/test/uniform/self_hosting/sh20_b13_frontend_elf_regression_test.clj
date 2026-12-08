(ns uniform.self-hosting.sh20-b13-frontend-elf-regression-test
  "Regression tests for Milestone 3C SH-18 / SH-20 real ELF64 x86_64 relocatable
  object emission and B13 provenance/manifest artifact bundle verification over
  verified B3 LLVM modules."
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

(def ^:private b13-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(defn- invoke-c9 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-c9 :compiler-artifact-plan? true}
   @c9-plan function arguments))

(defn- invoke-c10 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-c10 :compiler-artifact-plan? true}
   @c10-plan function arguments))

(defn- invoke-c11 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-c11 :compiler-artifact-plan? true}
   @c11-plan function arguments))

(defn- invoke-c13 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-c13 :compiler-artifact-plan? true}
   @c13-plan function arguments))

(defn- invoke-b3 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-b3 :compiler-artifact-plan? true}
   @b3-plan function arguments))

(defn- invoke-b13 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh20-regression-b13 :compiler-artifact-plan? true}
   @b13-plan function arguments))

(defn- current-llvm-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh20-b13-elf-regression"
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
            mir-ver (invoke-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
            opt (invoke-c13 'sh16-optimize-module-mir-result [mir mir-ver])
            opt-ver (invoke-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
            llvm (invoke-b3 'b3-build-module-llvm-result [opt opt-ver])
            llvm-ver (invoke-b3 'b3-verify-module-llvm-result [opt opt-ver llvm])]
        {:llvm llvm
         :llvm-verification llvm-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private elf-source
  (str
   "(ns uniform.sh20-elf-regression\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [inspect-entry]))\n\n"
   "(defn inspect-entry ^CompilerDatum [^CompilerDatum value ^CompilerDatum k]\n"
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

(def ^:private baseline-llvm-products
  (delay
    (current-llvm-products "sh20-accepted.uform" elf-source)))

(defn- build-args []
  (let [{:keys [llvm llvm-verification]} @baseline-llvm-products]
    [llvm llvm-verification]))

(deftest sh20-b13-emits-verified-elf64-object-and-provenance-bundle
  (let [[llvm llvm-ver] (build-args)
        temp-dir (.toFile (Files/createTempDirectory
                           "sh20-b13-emit"
                           (make-array java.nio.file.attribute.FileAttribute 0)))
        ir-file (java.io.File. temp-dir "module.ll")
        obj-file (java.io.File. temp-dir "module.o")]
    (try
      (let [elf-rec (probe/emit-and-verify-elf64-object! llvm {:ir-file ir-file :obj-file obj-file})
            bundle (invoke-b13 'sh20-build-module-artifact-bundle [llvm llvm-ver elf-rec])
            ver (invoke-b13 'sh20-verify-module-artifact-bundle [llvm llvm-ver elf-rec bundle])
            obj-bytes (Files/readAllBytes (.toPath obj-file))
            ir-bytes (Files/readAllBytes (.toPath ir-file))]
        (is (= :emitted (:status elf-rec)))
        (is (= :elf64 (:elf-class elf-rec)))
        (is (= :little (:elf-endianness elf-rec)))
        (is (= :relocatable (:elf-type elf-rec)))
        (is (= :x86_64 (:elf-machine elf-rec)))
        (is (zero? (:tool-exit elf-rec)))
        (is (.exists ir-file))
        (is (.exists obj-file))
        (is (= (count obj-bytes) (:object-byte-count elf-rec)))
        (is (= (count ir-bytes) (:ir-byte-count elf-rec)))
        (is (= (str "sha256:" (probe/sha256 obj-bytes)) (:object-sha256 elf-rec)))
        (is (= (str "sha256:" (probe/sha256 ir-bytes)) (:ir-sha256 elf-rec)))
        (is (= {:elf-class :elf64 :elf-endianness :little :elf-type :relocatable :elf-machine :x86_64
                :byte-count (count obj-bytes)}
               (probe/parse-elf64-header obj-bytes)))
        (is (= :accepted (:status bundle)) (pr-str (:diagnostics bundle)))
        (is (= :uniform/sh20-authenticated-module-b13-bundle-template (:artifact bundle)))
        (is (= :passed (:status ver)) (pr-str (:diagnostics ver)))
        (is (= :uniform/sh20-authenticated-module-b13-bundle-verification (:artifact ver)))
        (is (false? (:release? bundle)))
        (is (= (:object-sha256 elf-rec) (get-in bundle [:manifest :object-sha256])))
        (is (true? (get-in bundle [:artifact-graph :closed?]))))
      (finally
        (.delete ir-file)
        (.delete obj-file)
        (.delete temp-dir)))))

(deftest sh20-b13-enforces-all-ten-b13-diagnostic-rules-and-elf-header-checks
  (let [[llvm llvm-ver] (build-args)
        elf-rec (probe/emit-and-verify-elf64-object! llvm)
        bundle (invoke-b13 'sh20-build-module-artifact-bundle [llvm llvm-ver elf-rec])
        verify-rule (fn [er cand]
                      (-> (invoke-b13 'sh20-verify-module-artifact-bundle [llvm llvm-ver er cand])
                          :diagnostics
                          first
                          :rule))]
    (testing "B3-ABI header check rejects malformed/non-ELF64 objects"
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"shorter than 64 bytes"
                            (probe/parse-elf64-header (byte-array 10))))
      (let [bad-magic (byte-array 64)]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not ELF64"
                              (probe/parse-elf64-header bad-magic)))))

    (testing "B13-SCHEMA: malformed bundle or untrusted LLVM"
      (let [bad-build (invoke-b13 'sh20-build-module-artifact-bundle [(assoc llvm :status :rejected) llvm-ver elf-rec])]
        (is (= :rejected (:status bad-build)))
        (is (= "B13-SCHEMA" (get-in bad-build [:diagnostics 0 :rule]))))
      (is (= "B13-SCHEMA" (verify-rule elf-rec (dissoc bundle :manifest)))))

    (testing "B13-RELEASE: release-mode claim or tampered release gate blocked"
      (let [bad-build (invoke-b13 'sh20-build-module-artifact-bundle [llvm llvm-ver (assoc elf-rec :release-attempt? true)])]
        (is (= "B13-RELEASE" (get-in bad-build [:diagnostics 0 :rule]))))
      (is (= "B13-RELEASE" (verify-rule elf-rec (assoc bundle :release? true)))))

    (testing "B13-TARGET: wrong target/ABI/ELF64 summary"
      (is (= "B13-TARGET" (verify-rule elf-rec (assoc-in bundle [:target-runtime-abi-layout-summary :elf-machine] :aarch64)))))

    (testing "B13-HASH: hash record mismatch or substitution"
      (is (= "B13-HASH" (verify-rule elf-rec (assoc-in bundle [:hash-record :object-byte-count] 0))))
      (is (= "B13-HASH" (verify-rule elf-rec (assoc-in bundle [:manifest :runtime-check-count] 999999)))))

    (testing "B13-PROVENANCE: tampered module provenance"
      (is (= "B13-PROVENANCE" (verify-rule elf-rec (assoc bundle :provenance {:tampered true})))))

    (testing "B13-SOURCEMAP: tampered source debug map"
      (is (= "B13-SOURCEMAP" (verify-rule elf-rec (assoc-in bundle [:source-debug-map :source-map-entry-count] -1)))))

    (testing "B13-EVIDENCE: missing safety evidence or proofless UB flag"
      (is (= "B13-EVIDENCE" (verify-rule elf-rec (assoc-in bundle [:safety-proof-certificate-bundle :ub-sensitive-flags] [:nsw])))))

    (testing "B13-CONFORMANCE: failed clang or B3 conformance reference"
      (is (= "B13-CONFORMANCE" (verify-rule elf-rec (assoc-in bundle [:conformance-evidence-reference :clang-elf-emission-exit] 1)))))

    (testing "B13-REPRODUCIBILITY: tampered reproducibility record"
      (is (= "B13-REPRODUCIBILITY" (verify-rule elf-rec (assoc-in bundle [:reproducibility-record :optimization-level] :O3)))))

    (testing "B13-GRAPH: unclosed artifact graph"
      (is (= "B13-GRAPH" (verify-rule elf-rec (assoc-in bundle [:artifact-graph :closed?] false)))))))
