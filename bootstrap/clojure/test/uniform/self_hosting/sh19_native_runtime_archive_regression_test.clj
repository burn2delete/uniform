(ns uniform.self-hosting.sh19-native-runtime-archive-regression-test
  "Regression tests for Milestone 4B SH-19 / B3 Uniform-emitted x86_64-linux
  native runtime ABI object emission, collision-free module-namespaced ELF64
  symbols, static archive creation (libuniform_rt.a + libuniform_compiler_frontend.a),
  and independent cross-module symbol-closure verification."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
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
(def ^:private b3-plan (delay (compile-plan "language/compiler/src/uniform/backend/b3_llvm_backend_design.uform")))

(defn- invoke-plan [plan-delay engine function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine engine :compiler-artifact-plan? true}
   @plan-delay function arguments))

(defn- compile-module-to-elf [temp-dir comp-id virtual-name source-text]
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
        core (bootstrap/sh07-core-from-resolution-artifact c5 invocation)
        report (bootstrap/sh07-core-artifact-verification core invocation)
        coordinator (kernel-support/coordinator-verification core report)
        context (kernel-support/b47-context core report coordinator)
        request {:canonical-core-artifact (:canonical-core-artifact context)
                 :b47-context context
                 :coordinator-verification coordinator}
        typed (kernel-support/invoke-c7 'sh08-function-type-core-artifact [request])
        verification (kernel-support/invoke-c7 'sh08-verify-function-type-result [request typed])
        binding (kernel-support/seal-binding request typed verification)
        effected (kernel-support/leaf 'build-body-effect-result typed verification binding)
        effect-ver (kernel-support/leaf 'verify-body-effect-result typed verification binding effected)
        owned (invoke-plan c9-plan :sh19-c9 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan c9-plan :sh19-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan c10-plan :sh19-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan c10-plan :sh19-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan c11-plan :sh19-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan c11-plan :sh19-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan c13-plan :sh19-c13 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan c13-plan :sh19-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
        llvm (invoke-plan b3-plan :sh19-b3 'b3-build-module-llvm-result [opt opt-ver])
        llvm-ver (invoke-plan b3-plan :sh19-b3 'b3-verify-module-llvm-result [opt opt-ver llvm])
        comp-name (name comp-id)
        ir-file (java.io.File. temp-dir (str comp-name ".ll"))
        obj-file (java.io.File. temp-dir (str comp-name ".o"))
        elf-rec (probe/emit-and-verify-elf64-object! llvm {:ir-file ir-file :obj-file obj-file})]
    (is (= :passed (:status llvm-ver)))
    {:component-id comp-id
     :llvm llvm
     :obj-file obj-file
     :function-count (count (:function-order llvm))
     :object-sha256 (:object-sha256 elf-rec)}))

(def ^:private alpha-source
  (str
   "(ns uniform.sh19-alpha\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [alpha-fn]))\n\n"
   "(defn alpha-fn ^CompilerDatum [^CompilerDatum x]\n"
   "  (native-first-datum [x]))\n"))

(def ^:private beta-source
  (str
   "(ns uniform.sh19-beta\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [beta-fn]))\n\n"
   "(defn beta-fn ^CompilerDatum [^CompilerDatum x]\n"
   "  (native-first-datum [x]))\n"))

(deftest sh19-runtime-abi-module-emits-verified-ir-and-rejects-substitution
  (let [rt (invoke-plan b3-plan :uniform-sh19-rt 'b3-build-runtime-abi-llvm-module [])
        ver (invoke-plan b3-plan :uniform-sh19-rt 'b3-verify-runtime-abi-llvm-module [rt])
        tampered (invoke-plan b3-plan :uniform-sh19-rt 'b3-verify-runtime-abi-llvm-module
                              [(assoc rt :ir-lines ["; tampered"])])]
    (is (= :uniform/b3-x86_64-linux-runtime-abi-llvm-module (:artifact rt)))
    (is (= :accepted (:status rt)))
    (is (= 14 (count (:exported-symbols rt))))
    (is (= :passed (:status ver)))
    (is (= :rejected (:status tampered)))
    (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
    (is (= :runtime-abi-module-substitution (get-in tampered [:diagnostics 0 :reason])))))

(deftest sh19-namespaced-objects-archive-and-verify-symbol-closure-with-negative-checks
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh19-archive-regression"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [alpha (compile-module-to-elf temp-dir :sh19-alpha "alpha.uform" alpha-source)
            beta (compile-module-to-elf temp-dir :sh19-beta "beta.uform" beta-source)
            alpha-syms (vals (get-in alpha [:llvm :symbol-table]))
            beta-syms (vals (get-in beta [:llvm :symbol-table]))
            archive-dir (java.io.File. temp-dir "archive-out")
            res (probe/emit-and-verify-native-runtime-and-archive!
                 @b3-plan [alpha beta] archive-dir (fn [_] nil))
            ar-path (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
            ar-list (shell/sh ar-path "t" (.getAbsolutePath (java.io.File. archive-dir "libuniform_compiler_frontend.a")))
            manifest (edn/read-string (slurp (java.io.File. archive-dir "archive-manifest.edn")))]
        (testing "distinct modules emit collision-free module-namespaced LLVM symbols"
          (is (= ["@uniform_m_uniform_sh19_alpha_fn_0"] (vec alpha-syms)))
          (is (= ["@uniform_m_uniform_sh19_beta_fn_0"] (vec beta-syms))))
        (testing "two real ELF64 objects + uniform_rt.o archive cleanly with 0 duplicates and 0 unresolved symbols"
          (is (= :passed (:status res)))
          (is (= 3 (:member-count res)))
          (is (= 16 (:defined-symbol-count res)))
          (is (= 0 (:duplicate-symbol-count res)))
          (is (= 0 (:unresolved-symbol-count res)))
          (is (.exists (java.io.File. archive-dir "uniform_rt.o")))
          (is (.exists (java.io.File. archive-dir "libuniform_rt.a")))
          (is (.exists (java.io.File. archive-dir "libuniform_compiler_frontend.a")))
          (is (zero? (:exit ar-list)))
          (is (= 3 (count (remove clojure.string/blank? (clojure.string/split-lines (:out ar-list))))))
          (is (= res manifest)))
        (testing "rejects duplicate defined ELF64 symbols across members"
          (let [ex (try
                     (probe/emit-and-verify-native-runtime-and-archive!
                      @b3-plan [alpha alpha] nil (fn [_] nil))
                     nil
                     (catch clojure.lang.ExceptionInfo e (ex-data e)))]
            (is (= "B13-ARCHIVE-DUPLICATE-SYMBOL" (:id ex)))
            (is (some #{"uniform_m_uniform_sh19_alpha_fn_0"} (:duplicates ex)))))
        (testing "rejects unresolved external symbols outside uniform_rt_* closure"
          (let [bad-o (java.io.File. temp-dir "bad_extern.o")
                _ (probe/emit-and-verify-elf64-object!
                   {:header-lines ["; bad external ref"
                                   "target triple = \"x86_64-unknown-linux-gnu\""
                                   "declare ccc i64 @uniform_missing_extern()"
                                   "define ccc i64 @uniform_test_bad_caller() {"
                                   "entry:"
                                   "  %v = call ccc i64 @uniform_missing_extern()"
                                   "  ret i64 %v"
                                   "}"]
                    :declaration-lines [] :function-order [] :functions {}}
                   {:obj-file bad-o})
                ex (try
                     (probe/emit-and-verify-native-runtime-and-archive!
                      @b3-plan [{:component-id :bad-extern :obj-file bad-o :function-count 1}] nil (fn [_] nil))
                     nil
                     (catch clojure.lang.ExceptionInfo e (ex-data e)))]
            (is (= "B13-ARCHIVE-UNRESOLVED-SYMBOL" (:id ex)))
            (is (= ["uniform_missing_extern"] (:unresolved ex))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
