(ns uniform.self-hosting.sh18-native-scalar-execution-regression-test
  "Regression tests for Milestone 5A SH-18 + SH-19 real executable native scalar
  LLVM IR codegen (b3_native_codegen.uform), Uniform-emitted runtime IR
  (uniform_rt_native.ll), x86_64-unknown-linux-gnu ELF64 + ar archive verification,
  host native executable execution parity against Stage2 JVM oracle, and real
  checked overflow (exit 71) / divzero (exit 72) trap verification."
  (:require [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler-probe :as probe]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support])
  (:import [java.nio.file Files]))

(defn- compile-plan [relative-path]
  (let [source-path (kernel-support/path relative-path)
        source-text (slurp source-path :encoding "UTF-8")
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
    (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text)))

(def ^:private c9-plan (delay (compile-plan "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform")))
(def ^:private c10-plan (delay (compile-plan "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform")))
(def ^:private c11-plan (delay (compile-plan "language/compiler/src/uniform/compiler/c11_mir_specification.uform")))
(def ^:private c13-plan (delay (compile-plan "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform")))
(def ^:private b3-native-plan (delay (compile-plan "language/compiler/src/uniform/backend/b3_native_codegen.uform")))

(defn- invoke-plan [plan-delay engine function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine engine :compiler-artifact-plan? true}
   @plan-delay function arguments))

(def ^:private m5a-scalar-source
  (str
   "(ns uniform.m5-scalar\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [arith sum-to fact clamp fib-iter combined even-step? odd-step? trigger-overflow trigger-divzero]))\n\n"
   "(defn arith [^I64 a ^I64 b]\n"
   "  (let [x (exact-integer-add a b)\n"
   "        y (exact-integer-subtract x 1)\n"
   "        z (exact-integer-multiply y 2)]\n"
   "    (do\n"
   "      (exact-integer-add z 0)\n"
   "      (nonnegative-integer-quotient z 2))))\n\n"
   "(defn sum-to [^I64 n]\n"
   "  (let [limit (exact-integer-add n 0)]\n"
   "    (loop [i 0 acc 0]\n"
   "      (if (<= i limit)\n"
   "        (recur (exact-integer-add i 1) (exact-integer-add acc i))\n"
   "        acc))))\n\n"
   "(defn fact [^I64 n]\n"
   "  (let [limit (exact-integer-add n 0)]\n"
   "    (loop [i 1 acc 1]\n"
   "      (if (<= i limit)\n"
   "        (recur (exact-integer-add i 1) (exact-integer-multiply acc i))\n"
   "        acc))))\n\n"
   "(defn clamp [^I64 x ^I64 lo ^I64 hi]\n"
   "  (let [xv (exact-integer-add x 0)\n"
   "        lov (exact-integer-add lo 0)\n"
   "        hiv (exact-integer-add hi 0)]\n"
   "    (if (< xv lov)\n"
   "      lov\n"
   "      (if (> xv hiv)\n"
   "        hiv\n"
   "        xv))))\n\n"
   "(defn fib-iter [^I64 n]\n"
   "  (let [limit (exact-integer-add n 0)]\n"
   "    (loop [k 0 a 0 b 1]\n"
   "      (if (< k limit)\n"
   "        (recur (exact-integer-add k 1) b (exact-integer-add a b))\n"
   "        a))))\n\n"
   "(defn combined [^I64 a ^I64 b]\n"
   "  (exact-integer-add (arith a b) (sum-to a)))\n\n"
   "(defn even-step? ^Bool [^Bool done? ^I64 n]\n"
   "  (if done?\n"
   "    true\n"
   "    (odd-step? true n)))\n\n"
   "(defn odd-step? ^Bool [^Bool done? ^I64 n]\n"
   "  (if done?\n"
   "    false\n"
   "    (even-step? true n)))\n\n"
   "(defn trigger-overflow [^I64 x]\n"
   "  (exact-integer-add x 1))\n\n"
   "(defn trigger-divzero [^I64 a ^I64 b]\n"
   "  (nonnegative-integer-quotient a b))\n"))

(defn- compile-scalar-module-through-opt-mir [temp-dir virtual-name source-text]
  (let [source-file (java.io.File. temp-dir virtual-name)
        _ (spit source-file source-text :encoding "UTF-8")
        source-path (.getCanonicalPath source-file)
        reader-path (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        syntax-path (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        invocation {:reader-source-path reader-path
                    :authenticated-envelope-options {:source :development-current}
                    :syntax-source-selection
                    {:schema :uniform/sh04-development-syntax-selection-v1
                     :source-path syntax-path}
                    :macro-source-mode :development-current}
        c5 (bootstrap/compiler-c5-resolution-source-artifact
            source-path source-text
            {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
            reader-path invocation)
        core-outer (bootstrap/sh07-core-from-resolution-artifact c5 invocation)
        report (bootstrap/sh07-core-artifact-verification core-outer invocation)
        coordinator (kernel-support/coordinator-verification core-outer report)
        context (kernel-support/b47-context core-outer report coordinator)
        ca (:canonical-core-artifact context)
        request {:canonical-core-artifact ca
                 :b47-context context
                 :coordinator-verification coordinator}
        typed (kernel-support/invoke-c7 'sh08-function-type-core-artifact [request])
        verification (kernel-support/invoke-c7 'sh08-verify-function-type-result [request typed])
        binding (kernel-support/seal-binding request typed verification)
        effected (kernel-support/leaf 'build-body-effect-result typed verification binding)
        effect-ver (kernel-support/leaf 'verify-body-effect-result typed verification binding effected)
        owned (invoke-plan c9-plan :sh18-c9 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan c9-plan :sh18-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan c10-plan :sh18-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan c10-plan :sh18-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan c11-plan :sh18-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan c11-plan :sh18-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan c13-plan :sh18-c13 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan c13-plan :sh18-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))
        stage2-plan (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text)]
    {:core ca
     :opt-mir opt
     :opt-mir-ver opt-ver
     :stage2-plan stage2-plan}))

(deftest sh18-scalar-executable-runtime-verification
  (let [rt (invoke-plan b3-native-plan :sh18-rt 'b3-build-executable-runtime-llvm-module [])
        ver (invoke-plan b3-native-plan :sh18-rt 'b3-verify-executable-runtime-llvm-module [rt])
        tampered (invoke-plan b3-native-plan :sh18-rt 'b3-verify-executable-runtime-llvm-module
                              [(assoc rt :ir-lines ["; tampered"])])]
    (is (= :accepted (:status rt)))
    (is (= :passed (:status ver)))
    (is (= :rejected (:status tampered)))
    (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
    (is (= :executable-runtime-module-substitution (get-in tampered [:diagnostics 0 :reason])))))

(deftest sh18-scalar-elf64-archive-and-native-execution-parity
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh18-scalar-native"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [{:keys [core opt-mir opt-mir-ver stage2-plan]}
            (compile-scalar-module-through-opt-mir temp-dir "m5_scalar.uform" m5a-scalar-source)
            rt (invoke-plan b3-native-plan :sh18-b3 'b3-build-executable-runtime-llvm-module [])
            scalar-mod (invoke-plan b3-native-plan :sh18-b3 'b3-lower-native-scalar-module [core opt-mir opt-mir-ver])
            scalar-ver (invoke-plan b3-native-plan :sh18-b3 'b3-verify-native-scalar-module [core opt-mir opt-mir-ver scalar-mod])
            exports (:export-map scalar-mod)]
        (is (= :passed (:status opt-mir-ver)))
        (is (= :accepted (:status scalar-mod)))
        (is (= :passed (:status scalar-ver)))
        (is (pos? (:runtime-check-count scalar-mod)))

        (testing "Linux x86_64 ELF64 .o + POSIX ar rcS + /usr/bin/nm symbol closure"
          (let [mod-o (io/file temp-dir "m5_scalar.o")
                rt-o (io/file temp-dir "uniform_rt_native.o")
                mod-elf (probe/emit-and-verify-elf64-object! scalar-mod {:obj-file mod-o})
                rt-elf (probe/emit-and-verify-elf64-object! rt {:obj-file rt-o})
                ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
                ar-file (io/file temp-dir "libuniform_scalar_test.a")
                ar-res (shell/sh ar "rcS" (.getAbsolutePath ar-file)
                                 (.getAbsolutePath mod-o) (.getAbsolutePath rt-o))
                mod-syms (probe/inspect-elf64-object-symbols mod-o)
                rt-syms (probe/inspect-elf64-object-symbols rt-o)
                all-def (set/union (:defined mod-syms) (:defined rt-syms))
                all-undef (set/union (:undefined mod-syms) (:undefined rt-syms))
                allowed-libc #{"write" "exit"}
                unresolved (set/difference all-undef (set/union all-def allowed-libc))]
            (is (= :x86_64 (:elf-machine mod-elf)))
            (is (= :relocatable (:elf-type mod-elf)))
            (is (= :x86_64 (:elf-machine rt-elf)))
            (is (zero? (:exit ar-res)))
            (is (.exists ar-file))
            (is (= #{} (set/intersection (:defined mod-syms) (:defined rt-syms))))
            (is (= #{} unresolved))))

        (testing "Host native executable execution matches Stage2 JVM oracle (zero Clojure/JVM)"
          (let [fn-sym (fn [n] (get exports (symbol (name n))))
                driver-lines
                ["; M5A native parity test driver"
                 "declare ccc i64 @uniform_rt_print_i64(i64)"
                 (str "declare ccc i64 " (fn-sym 'arith) "(i64, i64)")
                 (str "declare ccc i64 " (fn-sym 'sum-to) "(i64)")
                 (str "declare ccc i64 " (fn-sym 'fact) "(i64)")
                 (str "declare ccc i64 " (fn-sym 'clamp) "(i64, i64, i64)")
                 (str "declare ccc i64 " (fn-sym 'fib-iter) "(i64)")
                 (str "declare ccc i64 " (fn-sym 'combined) "(i64, i64)")
                 (str "declare ccc i64 " (fn-sym 'even-step?) "(i64, i64)")
                 (str "declare ccc i64 " (fn-sym 'odd-step?) "(i64, i64)")
                 "define ccc i32 @main() {"
                 "entry:"
                 (str "  %v0 = call ccc i64 " (fn-sym 'arith) "(i64 7, i64 5)")
                 "  %p0 = call ccc i64 @uniform_rt_print_i64(i64 %v0)"
                 (str "  %v1 = call ccc i64 " (fn-sym 'sum-to) "(i64 10)")
                 "  %p1 = call ccc i64 @uniform_rt_print_i64(i64 %v1)"
                 (str "  %v2 = call ccc i64 " (fn-sym 'sum-to) "(i64 0)")
                 "  %p2 = call ccc i64 @uniform_rt_print_i64(i64 %v2)"
                 (str "  %v3 = call ccc i64 " (fn-sym 'fact) "(i64 6)")
                 "  %p3 = call ccc i64 @uniform_rt_print_i64(i64 %v3)"
                 (str "  %v4 = call ccc i64 " (fn-sym 'clamp) "(i64 -5, i64 0, i64 10)")
                 "  %p4 = call ccc i64 @uniform_rt_print_i64(i64 %v4)"
                 (str "  %v5 = call ccc i64 " (fn-sym 'clamp) "(i64 25, i64 0, i64 10)")
                 "  %p5 = call ccc i64 @uniform_rt_print_i64(i64 %v5)"
                 (str "  %v6 = call ccc i64 " (fn-sym 'clamp) "(i64 4, i64 0, i64 10)")
                 "  %p6 = call ccc i64 @uniform_rt_print_i64(i64 %v6)"
                 (str "  %v7 = call ccc i64 " (fn-sym 'fib-iter) "(i64 12)")
                 "  %p7 = call ccc i64 @uniform_rt_print_i64(i64 %v7)"
                 (str "  %v8 = call ccc i64 " (fn-sym 'combined) "(i64 6, i64 4)")
                 "  %p8 = call ccc i64 @uniform_rt_print_i64(i64 %v8)"
                 (str "  %v9 = call ccc i64 " (fn-sym 'even-step?) "(i64 0, i64 9)")
                 "  %p9 = call ccc i64 @uniform_rt_print_i64(i64 %v9)"
                 (str "  %v10 = call ccc i64 " (fn-sym 'odd-step?) "(i64 0, i64 9)")
                 "  %p10 = call ccc i64 @uniform_rt_print_i64(i64 %v10)"
                 "  ret i32 0"
                 "}"]
                run-res (probe/compile-and-run-host-native-llvm!
                         {:ir-modules [scalar-mod rt]
                          :driver-ir-lines driver-lines
                          :work-dir (io/file temp-dir "host-bin-ok")
                          :binary-name "m5a-parity"})
                native-lines (mapv #(Long/parseLong %) (str/split-lines (str/trim (:stdout run-res))))
                eval-jvm (fn [fn-name args]
                           (let [r (bootstrap/p15-s23-stage2-runtime-execute-function
                                    {:engine :sh18-oracle :compiler-artifact-plan? true}
                                    stage2-plan fn-name args)]
                             (if (boolean? r) (if r 1 0) r)))
                jvm-expected [(eval-jvm 'arith [7 5])
                              (eval-jvm 'sum-to [10])
                              (eval-jvm 'sum-to [0])
                              (eval-jvm 'fact [6])
                              (eval-jvm 'clamp [-5 0 10])
                              (eval-jvm 'clamp [25 0 10])
                              (eval-jvm 'clamp [4 0 10])
                              (eval-jvm 'fib-iter [12])
                              (eval-jvm 'combined [6 4])
                              (eval-jvm 'even-step? [false 9])
                              (eval-jvm 'odd-step? [false 9])]]
            (is (= :host-native-execution-harness (:execution-harness run-res)))
            (is (false? (:linux-release-evidence? run-res)))
            (is (zero? (:exit run-res)))
            (is (= "" (:stderr run-res)))
            (is (= jvm-expected native-lines))))

        (testing "Host native checked overflow traps with exit 71"
          (let [ov-sym (get exports 'trigger-overflow)
                ov-res (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [scalar-mod rt]
                         :driver-ir-lines [(str "declare ccc i64 " ov-sym "(i64)")
                                           "define ccc i32 @main() {"
                                           "entry:"
                                           (str "  %v = call ccc i64 " ov-sym "(i64 9223372036854775807)")
                                           "  ret i32 0"
                                           "}"]
                         :work-dir (io/file temp-dir "host-bin-ov")
                         :binary-name "m5a-ov"})]
            (is (= 71 (:exit ov-res)))
            (is (str/includes? (:stderr ov-res) "UNIFORM_TRAP: OVERFLOW"))))

        (testing "Host native checked divzero traps with exit 72"
          (let [dz-sym (get exports 'trigger-divzero)
                dz-res (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [scalar-mod rt]
                         :driver-ir-lines [(str "declare ccc i64 " dz-sym "(i64, i64)")
                                           "define ccc i32 @main() {"
                                           "entry:"
                                           (str "  %v = call ccc i64 " dz-sym "(i64 10, i64 0)")
                                           "  ret i32 0"
                                           "}"]
                         :work-dir (io/file temp-dir "host-bin-dz")
                         :binary-name "m5a-dz"})
                nn-res (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [scalar-mod rt]
                         :driver-ir-lines [(str "declare ccc i64 " dz-sym "(i64, i64)")
                                           "define ccc i32 @main() {"
                                           "entry:"
                                           (str "  %v = call ccc i64 " dz-sym "(i64 -5, i64 2)")
                                           "  ret i32 0"
                                           "}"]
                         :work-dir (io/file temp-dir "host-bin-nn")
                         :binary-name "m5a-nn"})]
            (is (= 72 (:exit dz-res)))
            (is (str/includes? (:stderr dz-res) "UNIFORM_TRAP: DIVZERO"))
            (is (= 72 (:exit nn-res)))
            (is (str/includes? (:stderr nn-res) "UNIFORM_TRAP: DIVZERO"))))

        (testing "Negative codegen verification rejects tampered IR and mismatched Core/MIR"
          (let [tampered (invoke-plan b3-native-plan :sh18-b3 'b3-verify-native-scalar-module
                                      [core opt-mir opt-mir-ver
                                       (assoc scalar-mod :declaration-lines ["; tampered"])])
                mismatched (invoke-plan b3-native-plan :sh18-b3 'b3-verify-native-scalar-module
                                        [(assoc core :artifact-id "sha256:0000000000000000000000000000000000000000000000000000000000000000")
                                         opt-mir opt-mir-ver scalar-mod])
                bad-lower (invoke-plan b3-native-plan :sh18-b3 'b3-lower-native-scalar-module
                                       [core (assoc opt-mir :status :rejected) opt-mir-ver])]
            (is (= :rejected (:status tampered)))
            (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
            (is (= :rejected (:status mismatched)))
            (is (= "B1-INPUT" (get-in mismatched [:diagnostics 0 :rule])))
            (is (= :rejected (:status bad-lower)))
            (is (= "B1-INPUT" (get-in bad-lower [:diagnostics 0 :rule]))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
