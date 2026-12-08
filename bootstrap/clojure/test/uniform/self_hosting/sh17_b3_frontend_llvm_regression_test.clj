(ns uniform.self-hosting.sh17-b3-frontend-llvm-regression-test
  "Regression tests for Milestone 3A C14 / B3 module-level x86_64-unknown-linux-gnu
  LLVM IR lowering, Uniform verification, and Clang syntax/ELF emission over
  verified SH-12 / C11 MIR modules."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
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

(def ^:private b3-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(defn- invoke-c9 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh17-regression-c9 :compiler-artifact-plan? true}
   @c9-plan function arguments))

(defn- invoke-c10 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh17-regression-c10 :compiler-artifact-plan? true}
   @c10-plan function arguments))

(defn- invoke-c11 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh17-regression-c11 :compiler-artifact-plan? true}
   @c11-plan function arguments))

(defn- invoke-b3 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh17-regression-b3 :compiler-artifact-plan? true}
   @b3-plan function arguments))

(defn- current-c11-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh17-b3-frontend-regression"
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

(def ^:private accepted-llvm-source
  (str
   "(ns uniform.sh17-b3-frontend-regression\n"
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
   "    (if (= scaled 2)\n"
   "      (if (= :map (native-value-kind head))\n"
   "        (native-data-map-assoc [head k value])\n"
   "        (native-first-datum [{}]))\n"
   "      (native-first-datum [{}]))))\n"))

(def ^:private baseline-mir-products
  (delay
    (current-c11-products "sh17-accepted.uform" accepted-llvm-source)))

(defn- build-args []
  (let [{:keys [mir mir-verification]} @baseline-mir-products]
    [mir mir-verification]))

(defn- render-llvm-text [llvm]
  (let [sw (java.io.StringWriter.)]
    (probe/write-llvm-ir-lines! llvm sw)
    (str sw)))

(deftest b3-module-llvm-lowers-verifies-and-emits-valid-x86-64-ir-and-elf
  (let [[mir mir-ver :as args] (build-args)
        llvm (invoke-b3 'b3-build-module-llvm-result args)
        ver (invoke-b3 'b3-verify-module-llvm-result [mir mir-ver llvm])
        summary (:llvm-summary llvm)
        ir-text (render-llvm-text llvm)
        clang (if (.canExecute (java.io.File. "/usr/bin/clang")) "/usr/bin/clang" "clang")
        obj-file (.toFile (Files/createTempFile "sh17-b3-elf" ".o"
                                                (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (is (= :accepted (:status llvm)) (pr-str (:diagnostics llvm)))
      (is (= :uniform/b3-authenticated-module-llvm-template (:artifact llvm)))
      (is (= :llvm-x86_64-linux (:target llvm)))
      (is (= "x86_64-unknown-linux-gnu" (:target-triple llvm)))
      (is (= :sysv-amd64 (:abi llvm) (:calling-convention llvm)))
      (is (= :elf (:object-format llvm)))
      (is (= :passed (:status ver)) (pr-str (:diagnostics ver)))
      (is (= :uniform/b3-authenticated-module-llvm-verification (:artifact ver)))
      (is (= [] (:emitted-metadata llvm) (:emitted-function-attributes llvm) (:ub-sensitive-flags llvm)))
      (is (= {} (:proof-to-metadata-map llvm)))
      (is (pos? (:phi-count summary)))
      (is (pos? (:runtime-check-count summary)))
      (is (= (get-in mir [:mir-summary :runtime-check-op-count])
             (:runtime-check-count summary)))
      (is (= (set (keys (:runtime-check-table mir)))
             (set (keys (:safety-preservation-map llvm)))))
      (is (str/includes? ir-text "target triple = \"x86_64-unknown-linux-gnu\""))
      (is (str/includes? ir-text "@uniform_rt_check"))
      (is (str/includes? ir-text "= phi i64 "))
      ;; Real LLVM IR syntax and SSA verification via clang
      (is (= :passed (:status (probe/verify-llvm-ir-with-clang! llvm))))
      ;; Real ELF object emission via clang
      (let [pb (ProcessBuilder. ^java.util.List
                                [clang "-x" "ir" "-target" "x86_64-unknown-linux-gnu"
                                 "-O0" "-c" "-o" (.getAbsolutePath obj-file) "-"])
            proc (.start pb)]
        (with-open [w (java.io.BufferedWriter.
                       (java.io.OutputStreamWriter. (.getOutputStream proc)
                                                    java.nio.charset.StandardCharsets/UTF_8))]
          (.write w ir-text)
          (.flush w))
        (let [stderr (slurp (.getErrorStream proc) :encoding "UTF-8")
              exit (.waitFor proc)
              bytes (Files/readAllBytes (.toPath obj-file))]
          (is (zero? exit) stderr)
          (is (>= (count bytes) 16))
          ;; ELF magic header: 0x7f 'E' 'L' 'F', EI_CLASS=2 (64-bit)
          (is (= [0x7f (int \E) (int \L) (int \F) 2]
                 (mapv #(bit-and 255 (int %)) (take 5 bytes))))))
      (finally
        (.delete obj-file)))))

(deftest b3-module-llvm-enforces-b3-diagnostic-rules
  (let [[mir mir-ver :as args] (build-args)
        llvm (invoke-b3 'b3-build-module-llvm-result args)
        rt-cid (first (keys (:runtime-check-table mir)))
        verify-rule (fn [cand]
                      (-> (invoke-b3 'b3-verify-module-llvm-result [mir mir-ver cand])
                          :diagnostics
                          first
                          :rule))]
    (testing "B1-INPUT: rejects unverified or tampered C11 MIR"
      (let [bad-build (invoke-b3 'b3-build-module-llvm-result [(assoc mir :status :rejected) mir-ver])]
        (is (= :rejected (:status bad-build)))
        (is (= "B1-INPUT" (get-in bad-build [:diagnostics 0 :rule]))))
      (let [bad-ver (invoke-b3 'b3-verify-module-llvm-result [mir (assoc mir-ver :status :rejected) llvm])]
        (is (= :rejected (:status bad-ver)))
        (is (= "B1-INPUT" (get-in bad-ver [:diagnostics 0 :rule])))))

    (testing "B3-MANIFEST: missing manifest or template envelope"
      (is (= "B3-MANIFEST" (verify-rule (dissoc llvm :manifest))))
      (is (= "B3-MANIFEST" (verify-rule (assoc llvm :functions nil)))))

    (testing "B3-TARGET: unpinned target triple, data layout, or unsupported host profile/target"
      (is (= "B3-TARGET" (verify-rule (assoc llvm :target-triple "arm64-apple-darwin"))))
      (is (= "B3-TARGET" (verify-rule (assoc-in llvm [:target-record :data-layout] "e"))))
      (let [bad-target-mir (assoc mir :target-request :llvm-arm64-darwin)
            bad-target-ver (assoc mir-ver :expected bad-target-mir :candidate bad-target-mir)
            bad-build (invoke-b3 'b3-build-module-llvm-result [bad-target-mir bad-target-ver])]
        (is (= :rejected (:status bad-build)))
        (is (= "B3-TARGET" (get-in bad-build [:diagnostics 0 :rule])))))

    (testing "B3-ABI: mismatched ABI, calling convention, or object format"
      (is (= "B3-ABI" (verify-rule (assoc llvm :abi :win64))))
      (is (= "B3-ABI" (verify-rule (assoc llvm :object-format :mach-o)))))

    (testing "B3-METADATA: proofless metadata or function attribute"
      (is (= "B3-METADATA" (verify-rule (assoc llvm :emitted-metadata [:noalias]))))
      (is (= "B3-METADATA" (verify-rule (assoc llvm :emitted-function-attributes [:readonly])))))

    (testing "B3-UB: proofless UB flag or stripped runtime-check preservation"
      (is (= "B3-UB" (verify-rule (assoc llvm :ub-sensitive-flags [:nsw]))))
      (when rt-cid
        (is (= "B3-UB" (verify-rule (update llvm :safety-preservation-map dissoc rt-cid))))))

    (testing "B3-RUNTIME: missing runtime ABI helper or tampered declarations"
      (is (= "B3-RUNTIME" (verify-rule (update llvm :runtime-abi-helper-map dissoc :call))))
      (is (= "B3-RUNTIME" (verify-rule (assoc llvm :declaration-lines [])))))

    (testing "B3-PASS: subtle output substitution caught by exact lowering recomputation"
      (is (= "B3-PASS" (verify-rule (assoc llvm :module-id [:llvm :tampered (:source-core mir)])))))))
