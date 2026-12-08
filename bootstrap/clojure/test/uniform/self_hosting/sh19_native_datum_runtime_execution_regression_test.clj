(ns uniform.self-hosting.sh19-native-datum-runtime-execution-regression-test
  "Regression tests for Milestone 5B SH-19 + SH-22 tagged CompilerDatum native
  heap runtime (uniform_rt_datum.ll), persistent immutable collections, UTF-8
  strings, deep structural equality, capability-checked file IO, Linux
  x86_64 ELF64 + ar archive symbol closure, host native execution parity
  against Stage2 JVM oracle, and real bounds/overflow/capability trap tests."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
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

(def ^:private m5b-datum-source
  (str
   "(ns uniform.m5-datum\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [build-and-update sum-vec check-envelope extra-ops bounds-oob datum-ov]))\n\n"
   "(defn build-and-update ^CompilerDatum [^CompilerDatum base ^CompilerDatum extra]\n"
   "  (let [m1 (native-data-map-assoc [base (native-first-datum [:status]) (native-first-datum [:accepted])])\n"
   "        m2 (native-vector-datum (native-data-map-insert-missing [m1 (native-first-datum [:extra]) extra]) 2)\n"
   "        same? (native-data-equal? base m1)]\n"
   "    (native-first-datum [{:base base :updated m2 :mutated? same? :count (native-collection-count m2)}])))\n\n"
   "(defn sum-vec ^CompilerDatum [^CompilerDatum xs]\n"
   "  (let [n (native-collection-count xs)]\n"
   "    (loop [i 0 acc 0]\n"
   "      (if (< i n)\n"
   "        (recur (exact-integer-add i 1)\n"
   "               (exact-integer-add acc (native-vector-datum xs i)))\n"
   "        (native-first-datum [acc])))))\n\n"
   "(defn check-envelope ^CompilerDatum [^CompilerDatum env]\n"
   "  (if (= :map (native-value-kind env))\n"
   "    (let [art (native-map-datum env :artifact)\n"
   "          ver (native-map-datum env :schema-version)\n"
   "          ok-art (native-data-equal? art (native-first-datum [:uniform/authenticated-envelope]))\n"
   "          ok-ver (native-data-equal? ver (native-first-datum [2]))]\n"
   "      (if (if ok-art ok-ver false)\n"
   "        (native-first-datum [{:artifact :uniform/envelope-check\n"
   "                              :status :accepted\n"
   "                              :subject-count (native-collection-count (native-map-datum env :identity-subjects))}])\n"
   "        (native-first-datum [{:artifact :uniform/envelope-check\n"
   "                              :status :rejected\n"
   "                              :reason :invalid-header}])))\n"
   "    (native-first-datum [{:artifact :uniform/envelope-check\n"
   "                          :status :rejected\n"
   "                          :reason :not-a-map}])))\n\n"
   "(defn extra-ops ^CompilerDatum [^String s ^Keyword k]\n"
   "  (let [tags #{:a :b :c}\n"
   "        tag-hit? (contains? tags k)\n"
   "        joined (str \"prefix-\" s)\n"
   "        v1 (conj [10 20] 30)\n"
   "        q (quote {:k 1 :v \"ok\"})]\n"
   "    (native-first-datum\n"
   "      [{:tag-hit? tag-hit?\n"
   "        :joined joined\n"
   "        :vec v1\n"
   "        :vec-cnt (count v1)\n"
   "        :quoted q\n"
   "        :eq-sets? (native-data-equal? (native-first-datum [#{:x :y}]) (native-first-datum [#{:y :x}]))}])))\n\n"
   "(defn bounds-oob ^CompilerDatum [^CompilerDatum v]\n"
   "  (native-vector-datum v 99))\n\n"
   "(defn datum-ov ^CompilerDatum [^CompilerDatum n]\n"
   "  (native-first-datum [(exact-integer-add n 1)]))\n"))

(defn- compile-datum-module-through-opt-mir [temp-dir virtual-name source-text]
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
        owned (invoke-plan c9-plan :sh19b-c9 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan c9-plan :sh19b-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan c10-plan :sh19b-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan c10-plan :sh19b-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan c11-plan :sh19b-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan c11-plan :sh19b-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan c13-plan :sh19b-c13 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan c13-plan :sh19b-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))
        stage2-plan (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text)]
    {:core ca
     :opt-mir opt
     :opt-mir-ver opt-ver
     :stage2-plan stage2-plan}))

(defn- escape-llvm-c [s]
  (-> s
      (str/replace "\\" "\\5C")
      (str/replace "\"" "\\22")
      (str/replace "\n" "\\0A")))

(deftest sh19-datum-heap-runtime-verification
  (let [rt (invoke-plan b3-native-plan :sh19b-rt 'b3-build-datum-runtime-llvm-module [])
        ver (invoke-plan b3-native-plan :sh19b-rt 'b3-verify-datum-runtime-llvm-module [rt])
        tampered (invoke-plan b3-native-plan :sh19b-rt 'b3-verify-datum-runtime-llvm-module
                              [(assoc rt :ir-lines ["; tampered"])])]
    (is (= :accepted (:status rt)))
    (is (<= 47 (count (:exported-symbols rt))))
    (is (= :passed (:status ver)))
    (is (= :rejected (:status tampered)))
    (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
    (is (= :datum-runtime-module-substitution (get-in tampered [:diagnostics 0 :reason])))))

(deftest sh19-datum-elf64-archive-native-parity-and-capability-io
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh19-datum-native"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [{:keys [core opt-mir opt-mir-ver stage2-plan]}
            (compile-datum-module-through-opt-mir temp-dir "m5_datum.uform" m5b-datum-source)
            rt (invoke-plan b3-native-plan :sh19b-b3 'b3-build-datum-runtime-llvm-module [])
            datum-mod (invoke-plan b3-native-plan :sh19b-b3 'b3-lower-native-datum-module [core opt-mir opt-mir-ver])
            datum-ver (invoke-plan b3-native-plan :sh19b-b3 'b3-verify-native-datum-module [core opt-mir opt-mir-ver datum-mod])
            exports (:export-map datum-mod)]
        (is (= :passed (:status opt-mir-ver)))
        (is (= :accepted (:status datum-mod)) (pr-str (:diagnostics datum-mod)))
        (is (= :passed (:status datum-ver)))
        (is (pos? (:runtime-check-count datum-mod)))
        (is (pos? (:constant-count datum-mod)))

        (testing "Linux x86_64 ELF64 .o + POSIX ar rcS + /usr/bin/nm symbol closure"
          (let [mod-o (io/file temp-dir "m5_datum.o")
                rt-o (io/file temp-dir "uniform_rt_datum.o")
                mod-elf (probe/emit-and-verify-elf64-object! datum-mod {:obj-file mod-o})
                rt-elf (probe/emit-and-verify-elf64-object! rt {:obj-file rt-o})
                ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
                ar-file (io/file temp-dir "libuniform_datum_test.a")
                ar-res (shell/sh ar "rcS" (.getAbsolutePath ar-file)
                                 (.getAbsolutePath mod-o) (.getAbsolutePath rt-o))
                mod-syms (probe/inspect-elf64-object-symbols mod-o)
                rt-syms (probe/inspect-elf64-object-symbols rt-o)
                all-def (set/union (:defined mod-syms) (:defined rt-syms))
                all-undef (set/union (:undefined mod-syms) (:undefined rt-syms))
                allowed-libc #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit" "fopen" "fwrite" "fclose" "realloc" "system"}
                unresolved (set/difference all-undef (set/union all-def allowed-libc))]
            (is (= :x86_64 (:elf-machine mod-elf)))
            (is (= :relocatable (:elf-type mod-elf)))
            (is (= :x86_64 (:elf-machine rt-elf)))
            (is (zero? (:exit ar-res)))
            (is (.exists ar-file))
            (is (= #{} (set/intersection (:defined mod-syms) (:defined rt-syms))))
            (is (= #{} unresolved))))

        (testing "Host native executable datum & authenticated-envelope parity vs Stage2 JVM"
          (let [fn-sym (fn [n] (get exports (symbol (name n))))
                driver-lines
                ["; M5B datum parity driver"
                 "declare ccc ptr @uniform_rt_datum_nil()"
                 "declare ccc ptr @uniform_rt_datum_int(i64)"
                 "declare ccc ptr @uniform_rt_datum_keyword(ptr, i64)"
                 "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                 "declare ccc ptr @uniform_rt_datum_vec_empty()"
                 "declare ccc ptr @uniform_rt_datum_map_empty()"
                 "declare ccc ptr @uniform_rt_datum_conj(ptr, ptr)"
                 "declare ccc ptr @uniform_rt_datum_map_assoc(ptr, ptr, ptr)"
                 "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"
                 (str "declare ccc ptr " (fn-sym 'build-and-update) "(ptr, ptr)")
                 (str "declare ccc ptr " (fn-sym 'sum-vec) "(ptr)")
                 (str "declare ccc ptr " (fn-sym 'check-envelope) "(ptr)")
                 (str "declare ccc ptr " (fn-sym 'extra-ops) "(ptr, ptr)")
                 "@.k.id = private unnamed_addr constant [3 x i8] c\"id\\00\""
                 "@.k.art = private unnamed_addr constant [9 x i8] c\"artifact\\00\""
                 "@.k.ver = private unnamed_addr constant [15 x i8] c\"schema-version\\00\""
                 "@.k.subj = private unnamed_addr constant [18 x i8] c\"identity-subjects\\00\""
                 "@.k.env = private unnamed_addr constant [31 x i8] c\"uniform/authenticated-envelope\\00\""
                 "@.k.s1 = private unnamed_addr constant [3 x i8] c\"s1\\00\""
                 "@.k.s2 = private unnamed_addr constant [3 x i8] c\"s2\\00\""
                 "@.k.b = private unnamed_addr constant [2 x i8] c\"b\\00\""
                 "@.s.u = private unnamed_addr constant [8 x i8] c\"uniform\\00\""
                 "@.s.ex = private unnamed_addr constant [5 x i8] c\"ok!\\0A\\00\""
                 "define ccc i32 @main() {"
                 "entry:"
                 "  %k_id = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.id, i64 2)"
                 "  %i_7 = call ccc ptr @uniform_rt_datum_int(i64 7)"
                 "  %m0 = call ccc ptr @uniform_rt_datum_map_empty()"
                 "  %base = call ccc ptr @uniform_rt_datum_map_assoc(ptr %m0, ptr %k_id, ptr %i_7)"
                 "  %extra = call ccc ptr @uniform_rt_datum_string(ptr @.s.ex, i64 4)"
                 (str "  %r0 = call ccc ptr " (fn-sym 'build-and-update) "(ptr %base, ptr %extra)")
                 "  %p0 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r0)"
                 "  %v0 = call ccc ptr @uniform_rt_datum_vec_empty()"
                 "  %i10 = call ccc ptr @uniform_rt_datum_int(i64 10)"
                 "  %i20 = call ccc ptr @uniform_rt_datum_int(i64 20)"
                 "  %i12 = call ccc ptr @uniform_rt_datum_int(i64 12)"
                 "  %v1 = call ccc ptr @uniform_rt_datum_conj(ptr %v0, ptr %i10)"
                 "  %v2 = call ccc ptr @uniform_rt_datum_conj(ptr %v1, ptr %i20)"
                 "  %v3 = call ccc ptr @uniform_rt_datum_conj(ptr %v2, ptr %i12)"
                 (str "  %r1 = call ccc ptr " (fn-sym 'sum-vec) "(ptr %v3)")
                 "  %p1 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r1)"
                 "  %k_art = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.art, i64 8)"
                 "  %k_ver = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.ver, i64 14)"
                 "  %k_subj = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.subj, i64 17)"
                 "  %v_art = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.env, i64 30)"
                 "  %v_ver = call ccc ptr @uniform_rt_datum_int(i64 2)"
                 "  %ks1 = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.s1, i64 2)"
                 "  %ks2 = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.s2, i64 2)"
                 "  %sv1 = call ccc ptr @uniform_rt_datum_conj(ptr %v0, ptr %ks1)"
                 "  %sv2 = call ccc ptr @uniform_rt_datum_conj(ptr %sv1, ptr %ks2)"
                 "  %e1 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %m0, ptr %k_art, ptr %v_art)"
                 "  %e2 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %e1, ptr %k_ver, ptr %v_ver)"
                 "  %e3 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %e2, ptr %k_subj, ptr %sv2)"
                 (str "  %r2 = call ccc ptr " (fn-sym 'check-envelope) "(ptr %e3)")
                 "  %p2 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r2)"
                 (str "  %r3 = call ccc ptr " (fn-sym 'check-envelope) "(ptr %base)")
                 "  %p3 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r3)"
                 (str "  %r4 = call ccc ptr " (fn-sym 'check-envelope) "(ptr %i10)")
                 "  %p4 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r4)"
                 "  %su = call ccc ptr @uniform_rt_datum_string(ptr @.s.u, i64 7)"
                 "  %kb = call ccc ptr @uniform_rt_datum_keyword(ptr @.k.b, i64 1)"
                 (str "  %r5 = call ccc ptr " (fn-sym 'extra-ops) "(ptr %su, ptr %kb)")
                 "  %p5 = call ccc ptr @uniform_rt_datum_print_edn(ptr %r5)"
                 "  ret i32 0"
                 "}"]
                run-res (probe/compile-and-run-host-native-llvm!
                         {:ir-modules [datum-mod rt]
                          :driver-ir-lines driver-lines
                          :work-dir (io/file temp-dir "host-bin-parity")
                          :binary-name "m5b-parity"})
                native-vals (mapv #(edn/read-string %) (str/split-lines (str/trim (:stdout run-res))))
                eval-jvm (fn [fn-name args]
                           (bootstrap/p15-s23-stage2-runtime-execute-function
                            {:engine :sh19b-oracle :compiler-artifact-plan? true}
                            stage2-plan fn-name args))
                jvm-vals [(eval-jvm 'build-and-update [{:id 7} "ok!\n"])
                          (eval-jvm 'sum-vec [[10 20 12]])
                          (eval-jvm 'check-envelope [{:artifact :uniform/authenticated-envelope
                                                      :schema-version 2
                                                      :identity-subjects [:s1 :s2]}])
                          (eval-jvm 'check-envelope [{:id 7}])
                          (eval-jvm 'check-envelope [10])
                          (eval-jvm 'extra-ops ["uniform" :b])]]
            (is (= :host-native-execution-harness (:execution-harness run-res)))
            (is (false? (:linux-release-evidence? run-res)))
            (is (zero? (:exit run-res)))
            (is (= "" (:stderr run-res)))
            (is (= jvm-vals native-vals))
            (is (false? (:mutated? (first native-vals))))
            (is (= {:id 7} (:base (first native-vals))))))

        (testing "Capability-checked file IO succeeds with valid prefix grant and fails closed (exit 74) on violations"
          (let [sample-file (io/file temp-dir "authorized.txt")
                sample-content "uniform-native-cap-io-v1\nline2"
                _ (spit sample-file sample-content :encoding "UTF-8")
                file-path (.getAbsolutePath sample-file)
                prefix-path (str (.getAbsolutePath temp-dir) "/")
                bad-prefix "/nonexistent/other-dir/"
                f-bytes (.getBytes file-path "UTF-8")
                p-bytes (.getBytes prefix-path "UTF-8")
                bp-bytes (.getBytes bad-prefix "UTF-8")
                f-len (alength f-bytes)
                p-len (alength p-bytes)
                bp-len (alength bp-bytes)
                mk-cap-driver
                (fn [mode]
                  ["declare ccc ptr @uniform_rt_datum_nil()"
                   "declare ccc ptr @uniform_rt_datum_int(i64)"
                   "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_fs_read_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"
                   (str "@.fpath = private unnamed_addr constant [" (+ f-len 1) " x i8] c\"" (escape-llvm-c file-path) "\\00\"")
                   (str "@.goodp = private unnamed_addr constant [" (+ p-len 1) " x i8] c\"" (escape-llvm-c prefix-path) "\\00\"")
                   (str "@.badp = private unnamed_addr constant [" (+ bp-len 1) " x i8] c\"" (escape-llvm-c bad-prefix) "\\00\"")
                   "define ccc i32 @main() {"
                   "entry:"
                   (str "  %fp = getelementptr inbounds [" (+ f-len 1) " x i8], ptr @.fpath, i64 0, i64 0")
                   (str "  %path_d = call ccc ptr @uniform_rt_datum_string(ptr %fp, i64 " f-len ")")
                   (case mode
                     :valid
                     (str "  %gp = getelementptr inbounds [" (+ p-len 1) " x i8], ptr @.goodp, i64 0, i64 0\n"
                          "  %grant = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr %gp, i64 " p-len ")")
                     :nil-grant
                     "  %grant = call ccc ptr @uniform_rt_datum_nil()"
                     :forged-int
                     "  %grant = call ccc ptr @uniform_rt_datum_int(i64 10)"
                     :wrong-prefix
                     (str "  %bp = getelementptr inbounds [" (+ bp-len 1) " x i8], ptr @.badp, i64 0, i64 0\n"
                          "  %grant = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr %bp, i64 " bp-len ")"))
                   "  %txt = call ccc ptr @uniform_rt_cap_read_file(ptr %grant, ptr %path_d)"
                   "  %pr = call ccc ptr @uniform_rt_datum_print_edn(ptr %txt)"
                   "  ret i32 0"
                   "}"])
                ok-res (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [rt]
                         :driver-ir-lines (mk-cap-driver :valid)
                         :work-dir (io/file temp-dir "cap-valid")
                         :binary-name "cap-valid"})
                nil-res (probe/compile-and-run-host-native-llvm!
                         {:ir-modules [rt]
                          :driver-ir-lines (mk-cap-driver :nil-grant)
                          :work-dir (io/file temp-dir "cap-nil")
                          :binary-name "cap-nil"})
                forged-res (probe/compile-and-run-host-native-llvm!
                            {:ir-modules [rt]
                             :driver-ir-lines (mk-cap-driver :forged-int)
                             :work-dir (io/file temp-dir "cap-forged")
                             :binary-name "cap-forged"})
                wrong-res (probe/compile-and-run-host-native-llvm!
                           {:ir-modules [rt]
                            :driver-ir-lines (mk-cap-driver :wrong-prefix)
                            :work-dir (io/file temp-dir "cap-wrong")
                            :binary-name "cap-wrong"})]
            (is (zero? (:exit ok-res)))
            (is (= sample-content (edn/read-string (str/trim (:stdout ok-res)))))
            (is (= 74 (:exit nil-res)))
            (is (str/includes? (:stderr nil-res) "UNIFORM_TRAP: CAPABILITY"))
            (is (= 74 (:exit forged-res)))
            (is (str/includes? (:stderr forged-res) "UNIFORM_TRAP: CAPABILITY"))
            (is (= 74 (:exit wrong-res)))
            (is (str/includes? (:stderr wrong-res) "UNIFORM_TRAP: CAPABILITY"))))

        (testing "Native bounds trap (exit 73) and overflow trap (exit 71)"
          (let [oob-sym (get exports 'bounds-oob)
                ov-sym (get exports 'datum-ov)
                oob-res (probe/compile-and-run-host-native-llvm!
                         {:ir-modules [datum-mod rt]
                          :driver-ir-lines ["declare ccc ptr @uniform_rt_datum_vec_empty()"
                                            (str "declare ccc ptr " oob-sym "(ptr)")
                                            "define ccc i32 @main() {"
                                            "entry:"
                                            "  %v = call ccc ptr @uniform_rt_datum_vec_empty()"
                                            (str "  %r = call ccc ptr " oob-sym "(ptr %v)")
                                            "  ret i32 0"
                                            "}"]
                          :work-dir (io/file temp-dir "trap-bounds")
                          :binary-name "trap-bounds"})
                ov-res (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [datum-mod rt]
                         :driver-ir-lines ["declare ccc ptr @uniform_rt_datum_int(i64)"
                                           (str "declare ccc ptr " ov-sym "(ptr)")
                                           "define ccc i32 @main() {"
                                           "entry:"
                                           "  %max = call ccc ptr @uniform_rt_datum_int(i64 9223372036854775807)"
                                           (str "  %r = call ccc ptr " ov-sym "(ptr %max)")
                                           "  ret i32 0"
                                           "}"]
                         :work-dir (io/file temp-dir "trap-ov")
                         :binary-name "trap-ov"})]
            (is (= 73 (:exit oob-res)))
            (is (str/includes? (:stderr oob-res) "UNIFORM_TRAP: BOUNDS"))
            (is (= 71 (:exit ov-res)))
            (is (str/includes? (:stderr ov-res) "UNIFORM_TRAP: OVERFLOW"))))

        (testing "Negative codegen verification rejects tampered datum module and mismatched Core/MIR"
          (let [tampered (invoke-plan b3-native-plan :sh19b-b3 'b3-verify-native-datum-module
                                      [core opt-mir opt-mir-ver
                                       (assoc datum-mod :declaration-lines ["; tampered"])])
                mismatched (invoke-plan b3-native-plan :sh19b-b3 'b3-verify-native-datum-module
                                        [(assoc core :artifact-id "sha256:0000000000000000000000000000000000000000000000000000000000000000")
                                         opt-mir opt-mir-ver datum-mod])]
            (is (= :rejected (:status tampered)))
            (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
            (is (= :rejected (:status mismatched)))
            (is (= "B1-INPUT" (get-in mismatched [:diagnostics 0 :rule]))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
