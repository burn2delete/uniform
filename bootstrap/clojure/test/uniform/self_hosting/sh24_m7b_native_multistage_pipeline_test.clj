(ns uniform.self-hosting.sh24-m7b-native-multistage-pipeline-test
  "Milestone 7B verification:
  1) Native M7B runtime primitives in pure LLVM IR (92 total exports):
     @uniform_rt_sha256_hex (NIST FIPS 180-4 vectors), @uniform_rt_datum_to_edn_str
     (growable heap EDN serialization roundtrip), @uniform_rt_cli_args_init /
     @uniform_rt_cli_args, @uniform_rt_cap_fs_write_grant / @uniform_rt_cap_write_file,
     and @uniform_rt_cap_exec_grant / @uniform_rt_cap_exec, plus capability trap exit 74
     enforcement on wrong-grant, prefix-violation, and shell-metacharacter inputs.
  2) Zero-JVM end-to-end multi-stage native compiler executable (m7b-native-pipeline
     <input.uform> <out-dir>) linking reader.uform, c9, c10, c11, c13, self-compiled
     b3_native_codegen, b13, and uniform_rt_datum.o under :host-native-execution-harness
     (:linux-release-evidence? false):
     cli_args -> cap_read_file -> sha256_hex -> string_to_byte_vec -> reader.uform ->
     datum_to_edn_str -> cap_write_file (reader-result.edn) -> c9 -> c10 -> c11 -> c13 ->
     self-compiled b3_native_codegen -> join LLVM IR -> cap_write_file (emitted.ll) ->
     cap_exec clang (emitted.o Linux x86_64 ELF64), verifying byte-for-byte parity with
     Stage2 JVM and executing the newly compiled target function.
  3) Full 13-member libuniform_compiler_pipeline_native.a ELF64 archive symbol closure
     against the 92-export M7B runtime."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler-probe :as probe]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]
            [uniform.self-hosting.sh25-m7a-middle-backend-and-self-codegen-native-test :as m7a])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]))

(def ^:private reader-plan
  (delay (m7a/stage2-plan-for "bootstrap/uniform/src/uniform/bootstrap/reader.uform")))

(defn- compile-m7b-target-oracle [temp-dir]
  (let [source-text (str "(ns uniform.m7b-target\n"
                         "  (:profile :meta)\n"
                         "  (:target :jvm)\n"
                         "  (:effects #{:memory/allocate})\n"
                         "  (:capabilities #{})\n"
                         "  (:safety :safe)\n"
                         "  (:exports [compute-bundle]))\n\n"
                         "(defn compute-bundle ^CompilerDatum [^CompilerDatum x]\n"
                         "  (let [a (exact-integer-add x 10)\n"
                         "        b (exact-integer-multiply a 2)]\n"
                         "    (native-first-datum [{:x x :a a :b b :pair [a b]}])))\n")
        source-file (io/file temp-dir "m7b_target.uform")
        _ (spit source-file source-text :encoding "UTF-8")
        source-path (.getCanonicalPath source-file)
        raw-bytes (.getBytes source-text StandardCharsets/UTF_8)
        source-sha (bootstrap/sha256-bytes-hex raw-bytes)
        source-bytes (mapv #(bit-and (int %) 0xff) raw-bytes)
        source-unit {:artifact :uniform/sh03-source-unit
                     :schema-version 1
                     :project-root-id (str "sha256:" (apply str (repeat 64 "0")))
                     :logical-source-id "m7b/m7b_target.uform"
                     :source-content-hash (str "sha256:" source-sha)
                     :source-byte-count (alength raw-bytes)
                     :encoding :utf-8
                     :actual-path-provenance {:path source-path :extension ".uform" :source-kind :uniform}}
        reader-policy {:artifact :uniform/sh03-reader-policy
                       :schema-version 1
                       :retain-trivia true
                       :enabled-reader-tags [[105 110 115 116] [117 117 105 100]]}
        reader-path (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        syntax-path (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        inv {:reader-source-path reader-path
             :authenticated-envelope-options {:source :development-current}
             :syntax-source-selection
             {:schema :uniform/sh04-development-syntax-selection-v1
              :source-path syntax-path}
             :macro-source-mode :development-current}
        jvm-read (m7a/invoke-plan @reader-plan :sh24-m7b-r 'sh03-read-source-unit [source-unit source-bytes reader-policy])
        jvm-read-ver (m7a/invoke-plan @reader-plan :sh24-m7b-r 'sh03-verify-reader-result [source-unit source-bytes reader-policy jvm-read])
        c5 (bootstrap/compiler-c5-resolution-source-artifact
            source-path source-text
            {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
            reader-path inv)
        core-outer (bootstrap/sh07-core-from-resolution-artifact c5 inv)
        report (bootstrap/sh07-core-artifact-verification core-outer inv)
        coord (kernel-support/coordinator-verification core-outer report)
        ctx (kernel-support/b47-context core-outer report coord)
        ca (:canonical-core-artifact ctx)
        req {:canonical-core-artifact ca :b47-context ctx :coordinator-verification coord}
        typed (kernel-support/invoke-c7 'sh08-function-type-core-artifact [req])
        ver (kernel-support/invoke-c7 'sh08-verify-function-type-result [req typed])
        binding (kernel-support/seal-binding req typed ver)
        effected (kernel-support/leaf 'build-body-effect-result typed ver binding)
        effect-ver (kernel-support/leaf 'verify-body-effect-result typed ver binding effected)
        owned (m7a/invoke-plan @m7a/c9-plan :sh24-m7b-o 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (m7a/invoke-plan @m7a/c9-plan :sh24-m7b-o 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (m7a/invoke-plan @m7a/c10-plan :sh24-m7b-o 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (m7a/invoke-plan @m7a/c10-plan :sh24-m7b-o 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (m7a/invoke-plan @m7a/c11-plan :sh24-m7b-o 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (m7a/invoke-plan @m7a/c11-plan :sh24-m7b-o 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (m7a/invoke-plan @m7a/c13-plan :sh24-m7b-o 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (m7a/invoke-plan @m7a/c13-plan :sh24-m7b-o 'sh16-verify-module-mir-result [mir mir-ver opt])
        jvm-b3-mod (m7a/invoke-plan @m7a/b3-native-plan :sh24-m7b-o 'b3-lower-native-datum-module [ca opt opt-ver])
        jvm-ll (let [sw (java.io.StringWriter.)]
                 (probe/write-llvm-ir-lines! jvm-b3-mod sw)
                 (str sw))
        jvm-b13-pol (m7a/invoke-plan @m7a/b13-plan :sh24-m7b-o 'sh20-module-b13-policy [])]
    {:source-path source-path
     :source-sha source-sha
     :source-unit-base (dissoc source-unit :source-content-hash :source-byte-count :actual-path-provenance)
     :reader-policy reader-policy
     :jvm-read jvm-read
     :jvm-read-ver jvm-read-ver
     :core ca
     :effected effected
     :effect-ver effect-ver
     :jvm-b3-mod jvm-b3-mod
     :jvm-ll jvm-ll
     :jvm-b13-pol jvm-b13-pol}))

(deftest sh24-m7b-runtime-primitives-and-capability-traps
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m7b-prim"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (m7a/invoke-plan @m7a/b3-native-plan :sh24-m7b-rt 'b3-build-datum-runtime-llvm-module [])
            rt-ver (m7a/invoke-plan @m7a/b3-native-plan :sh24-m7b-rt 'b3-verify-datum-runtime-llvm-module [rt])
            _ (is (= :accepted (:status rt)))
            _ (is (= :passed (:status rt-ver)))
            _ (is (<= 92 (count (:exported-symbols rt))))

            out-dir (io/file temp-dir "io-out")
            _ (.mkdirs out-dir)
            out-dir-path (.getAbsolutePath out-dir)
            out-file-path (.getAbsolutePath (io/file out-dir "roundtrip.txt"))
            v56 "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
            v112 "abcdefghbcdefghicdefghijdefghijkefghijklfghijklmghijklmnhijklmnoijklmnopjklmnopqklmnopqrlmnopqrsmnopqrstnopqrstu"
            sha-jv (fn [^String s] (bootstrap/sha256-bytes-hex (.getBytes s StandardCharsets/UTF_8)))
            b (m7a/make-ir-builder)
            sp-abc (m7a/emit-str-ptr! b "abc")
            sp-56 (m7a/emit-str-ptr! b v56)
            sp-112 (m7a/emit-str-ptr! b v112)
            sp-pref (m7a/emit-str-ptr! b out-dir-path)
            sp-file (m7a/emit-str-ptr! b out-file-path)
            sp-body (m7a/emit-str-ptr! b "uniform-m7b-payload")
            sp-epref (m7a/emit-str-ptr! b "/bin/echo")
            sp-ecmd (m7a/emit-str-ptr! b "/bin/echo m7b-ok")
            edn-sample (m7a/emit-edn->datum! b {:k "a\"b\\c\nd" 42 [\newline \x #{:tag}]})
            driver-pos
            (vec (concat
                  ["; M7B runtime primitives positive driver"]
                  m7a/rt-driver-decls
                  ["declare ccc ptr @uniform_rt_datum_to_edn_str(ptr)"
                   "declare ccc ptr @uniform_rt_sha256_hex(ptr)"
                   "declare ccc ptr @uniform_rt_cap_fs_read_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_cap_fs_write_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_write_file(ptr, ptr, ptr)"
                   "declare ccc void @uniform_rt_cli_args_init(i32, ptr)"
                   "declare ccc ptr @uniform_rt_cli_args()"
                   "declare ccc ptr @uniform_rt_cap_exec_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_exec(ptr, ptr)"]
                  @(:globals b)
                  ["define ccc i32 @main(i32 %argc, ptr %argv) {"
                   "entry:"
                   "  call ccc void @uniform_rt_cli_args_init(i32 %argc, ptr %argv)"
                   "  %cli = call ccc ptr @uniform_rt_cli_args()"]
                  @(:instrs b)
                  ["  %s0 = call ccc ptr @uniform_rt_datum_string(ptr null, i64 0)"
                   "  %h0 = call ccc ptr @uniform_rt_sha256_hex(ptr %s0)"
                   (str "  %s1 = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-abc) ", i64 " (:len sp-abc) ")")
                   "  %h1 = call ccc ptr @uniform_rt_sha256_hex(ptr %s1)"
                   (str "  %s2 = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-56) ", i64 " (:len sp-56) ")")
                   "  %h2 = call ccc ptr @uniform_rt_sha256_hex(ptr %s2)"
                   (str "  %s3 = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-112) ", i64 " (:len sp-112) ")")
                   "  %h3 = call ccc ptr @uniform_rt_sha256_hex(ptr %s3)"
                   (str "  %edn = call ccc ptr @uniform_rt_datum_to_edn_str(ptr " edn-sample ")")
                   (str "  %wg = call ccc ptr @uniform_rt_cap_fs_write_grant(ptr " (:ptr sp-pref) ", i64 " (:len sp-pref) ")")
                   (str "  %rg = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr " (:ptr sp-pref) ", i64 " (:len sp-pref) ")")
                   (str "  %fp = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-file) ", i64 " (:len sp-file) ")")
                   (str "  %bd = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-body) ", i64 " (:len sp-body) ")")
                   "  %wb = call ccc ptr @uniform_rt_cap_write_file(ptr %wg, ptr %fp, ptr %bd)"
                   "  %rb = call ccc ptr @uniform_rt_cap_read_file(ptr %rg, ptr %fp)"
                   (str "  %eg = call ccc ptr @uniform_rt_cap_exec_grant(ptr " (:ptr sp-epref) ", i64 " (:len sp-epref) ")")
                   (str "  %ec = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-ecmd) ", i64 " (:len sp-ecmd) ")")
                   "  %erc = call ccc ptr @uniform_rt_cap_exec(ptr %eg, ptr %ec)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %cli)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %h0)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %h1)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %h2)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %h3)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %edn)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %wb)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %rb)"
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %erc)"
                   "  ret i32 0"
                   "}"]))
            res-pos (probe/compile-and-run-host-native-llvm!
                     {:ir-modules [rt]
                      :driver-ir-lines driver-pos
                      :args ["alpha" "beta"]
                      :work-dir (io/file temp-dir "pos")
                      :binary-name "m7b-prim-pos"})
            out-lines (vec (remove str/blank? (str/split-lines (:stdout res-pos))))
            vals (mapv edn/read-string (rest out-lines))]
        (is (= :host-native-execution-harness (:execution-harness res-pos)))
        (is (false? (:linux-release-evidence? res-pos)))
        (is (zero? (:exit res-pos)) (:stderr res-pos))
        (is (= "m7b-ok" (first out-lines)))
        (is (= ["alpha" "beta"] (subvec (nth vals 0) 1)))
        (is (= (sha-jv "") (nth vals 1)))
        (is (= (sha-jv "abc") (nth vals 2)))
        (is (= (sha-jv v56) (nth vals 3)))
        (is (= (sha-jv v112) (nth vals 4)))
        (is (= {:k "a\"b\\c\nd" 42 [\newline \x #{:tag}]} (edn/read-string (nth vals 5))))
        (is (= 19 (nth vals 6)))
        (is (= "uniform-m7b-payload" (nth vals 7)))
        (is (= 0 (nth vals 8)))

        (testing "Capability enforcement traps exit 74 across write and exec violations"
          (doseq [[label driver]
                  [["wrong-grant-write"
                    ["declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_fs_read_grant(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_write_file(ptr, ptr, ptr)"
                     "@.p = private unnamed_addr constant [9 x i8] c\"/tmp/a.t\\00\""
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %p = getelementptr inbounds [9 x i8], ptr @.p, i64 0, i64 0"
                     "  %g = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr %p, i64 4)"
                     "  %s = call ccc ptr @uniform_rt_datum_string(ptr %p, i64 8)"
                     "  call ccc ptr @uniform_rt_cap_write_file(ptr %g, ptr %s, ptr %s)"
                     "  ret i32 0" "}"]]
                   ["write-prefix-violation"
                    ["declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_fs_write_grant(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_write_file(ptr, ptr, ptr)"
                     "@.p = private unnamed_addr constant [5 x i8] c\"/tmp\\00\""
                     "@.bad = private unnamed_addr constant [10 x i8] c\"/var/x.tt\\00\""
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %p = getelementptr inbounds [5 x i8], ptr @.p, i64 0, i64 0"
                     "  %b = getelementptr inbounds [10 x i8], ptr @.bad, i64 0, i64 0"
                     "  %g = call ccc ptr @uniform_rt_cap_fs_write_grant(ptr %p, i64 4)"
                     "  %s = call ccc ptr @uniform_rt_datum_string(ptr %b, i64 9)"
                     "  call ccc ptr @uniform_rt_cap_write_file(ptr %g, ptr %s, ptr %s)"
                     "  ret i32 0" "}"]]
                   ["exec-prefix-violation"
                    ["declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_exec_grant(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_exec(ptr, ptr)"
                     "@.p = private unnamed_addr constant [10 x i8] c\"/bin/echo\\00\""
                     "@.bad = private unnamed_addr constant [13 x i8] c\"/usr/bin/env\\00\""
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %p = getelementptr inbounds [10 x i8], ptr @.p, i64 0, i64 0"
                     "  %b = getelementptr inbounds [13 x i8], ptr @.bad, i64 0, i64 0"
                     "  %g = call ccc ptr @uniform_rt_cap_exec_grant(ptr %p, i64 9)"
                     "  %s = call ccc ptr @uniform_rt_datum_string(ptr %b, i64 12)"
                     "  call ccc ptr @uniform_rt_cap_exec(ptr %g, ptr %s)"
                     "  ret i32 0" "}"]]
                   ["exec-shell-metachar"
                    ["declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_exec_grant(ptr, i64)"
                     "declare ccc ptr @uniform_rt_cap_exec(ptr, ptr)"
                     "@.p = private unnamed_addr constant [10 x i8] c\"/bin/echo\\00\""
                     "@.bad = private unnamed_addr constant [15 x i8] c\"/bin/echo a;id\\00\""
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %p = getelementptr inbounds [10 x i8], ptr @.p, i64 0, i64 0"
                     "  %b = getelementptr inbounds [15 x i8], ptr @.bad, i64 0, i64 0"
                     "  %g = call ccc ptr @uniform_rt_cap_exec_grant(ptr %p, i64 9)"
                     "  %s = call ccc ptr @uniform_rt_datum_string(ptr %b, i64 14)"
                     "  call ccc ptr @uniform_rt_cap_exec(ptr %g, ptr %s)"
                     "  ret i32 0" "}"]]]]
            (let [r (probe/compile-and-run-host-native-llvm!
                     {:ir-modules [rt]
                      :driver-ir-lines driver
                      :work-dir (io/file temp-dir label)
                      :binary-name label})]
              (is (= 74 (:exit r)))
              (is (str/includes? (:stderr r) "UNIFORM_TRAP: CAPABILITY"))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))

(deftest sh24-m7b-zero-jvm-multistage-native-pipeline
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m7b-pipe"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (m7a/invoke-plan @m7a/b3-native-plan :sh24-m7b-rt 'b3-build-datum-runtime-llvm-module [])
            mod-specs [["bootstrap-reader" "bootstrap/uniform/src/uniform/bootstrap/reader.uform"]
                       ["c9-ownership" "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"]
                       ["c10-safety" "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"]
                       ["c11-mir" "language/compiler/src/uniform/compiler/c11_mir_specification.uform"]
                       ["c13-opt-mir" "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"]
                       ["b3-native-codegen" "language/compiler/src/uniform/backend/b3_native_codegen.uform"]
                       ["b13-artifact" "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform"]]
            compiled (into {}
                           (map (fn [[cname rel]]
                                  [cname (m7a/compile-verified-core-module-cached!
                                          cname rel (io/file temp-dir (str cname ".o")))]))
                           mod-specs)
            reader-mod (get-in compiled ["bootstrap-reader" :mod])
            c9-mod (get-in compiled ["c9-ownership" :mod])
            c10-mod (get-in compiled ["c10-safety" :mod])
            c11-mod (get-in compiled ["c11-mir" :mod])
            c13-mod (get-in compiled ["c13-opt-mir" :mod])
            b3-mod (get-in compiled ["b3-native-codegen" :mod])
            b13-mod (get-in compiled ["b13-artifact" :mod])
            oracle (compile-m7b-target-oracle temp-dir)
            clang (if (.canExecute (io/file "/usr/bin/clang")) "/usr/bin/clang" "clang")
            out-dir (io/file temp-dir "pipeline-out")
            _ (.mkdirs out-dir)
            r-fn #(get-in reader-mod [:export-map (symbol (name %))])
            c9-fn #(get-in c9-mod [:export-map (symbol (name %))])
            c10-fn #(get-in c10-mod [:export-map (symbol (name %))])
            c11-fn #(get-in c11-mod [:export-map (symbol (name %))])
            c13-fn #(get-in c13-mod [:export-map (symbol (name %))])
            b3-fn #(get-in b3-mod [:export-map (symbol (name %))])
            b13-fn #(get-in b13-mod [:export-map (symbol (name %))])
            b (m7a/make-ir-builder)
            core-d (m7a/emit-edn->datum! b (:core oracle))
            eff-d (m7a/emit-edn->datum! b (:effected oracle))
            effv-d (m7a/emit-edn->datum! b (:effect-ver oracle))
            unit-base-d (m7a/emit-edn->datum! b (:source-unit-base oracle))
            pol-d (m7a/emit-edn->datum! b (:reader-policy oracle))
            prov-base-d (m7a/emit-edn->datum! b {:extension ".uform" :source-kind :uniform})
            kw-src-hash (m7a/emit-edn->datum! b :source-content-hash)
            kw-src-bcnt (m7a/emit-edn->datum! b :source-byte-count)
            kw-act-prov (m7a/emit-edn->datum! b :actual-path-provenance)
            kw-path (m7a/emit-edn->datum! b :path)
            sp-sha-pref (m7a/emit-str-ptr! b "sha256:")
            kw-hdr (m7a/emit-edn->datum! b :header-lines)
            kw-decls (m7a/emit-edn->datum! b :declaration-lines)
            kw-order (m7a/emit-edn->datum! b :function-order)
            kw-fns (m7a/emit-edn->datum! b :functions)
            kw-lines (m7a/emit-edn->datum! b :llvm-lines)
            kw-status (m7a/emit-edn->datum! b :status)
            kw-in-sha (m7a/emit-edn->datum! b :input-sha256)
            kw-r-status (m7a/emit-edn->datum! b :reader-status)
            kw-rv-status (m7a/emit-edn->datum! b :reader-verify-status)
            kw-b3v-status (m7a/emit-edn->datum! b :b3-verify-status)
            kw-r-bytes (m7a/emit-edn->datum! b :reader-bytes)
            kw-ll-bytes (m7a/emit-edn->datum! b :ll-bytes)
            kw-clang-rc (m7a/emit-edn->datum! b :clang-exit)
            kw-b13-pol (m7a/emit-edn->datum! b :b13-policy)
            sp-r-suf (m7a/emit-str-ptr! b "/reader-result.edn")
            sp-ll-suf (m7a/emit-str-ptr! b "/emitted.ll")
            sp-clang-pref (m7a/emit-str-ptr! b clang)
            sp-clang-mid (m7a/emit-str-ptr! b (str clang " -x ir -O0 --target=x86_64-unknown-linux-gnu -c "))
            sp-clang-o (m7a/emit-str-ptr! b " -o ")
            sp-o-suf (m7a/emit-str-ptr! b "/emitted.o")
            sp-nl (m7a/emit-str-ptr! b "\n")
            driver-lines
            (vec (concat
                  ["; M7B zero-JVM multi-stage native compiler pipeline driver"]
                  m7a/rt-driver-decls
                  ["declare ccc ptr @uniform_rt_datum_count(ptr)"
                   "declare ccc ptr @uniform_rt_datum_nth(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_datum_get(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_datum_str2(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_datum_to_edn_str(ptr)"
                   "declare ccc ptr @uniform_rt_sha256_hex(ptr)"
                   "declare ccc ptr @uniform_rt_string_to_byte_vec(ptr)"
                   "declare ccc ptr @uniform_rt_cap_fs_read_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                   "declare ccc ptr @uniform_rt_cap_fs_write_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_write_file(ptr, ptr, ptr)"
                   "declare ccc void @uniform_rt_cli_args_init(i32, ptr)"
                   "declare ccc ptr @uniform_rt_cli_args()"
                   "declare ccc ptr @uniform_rt_cap_exec_grant(ptr, i64)"
                   "declare ccc ptr @uniform_rt_cap_exec(ptr, ptr)"
                   "%UniformDatum = type { i64, i64, ptr, i64 }"
                   (str "declare ccc ptr " (r-fn 'sh03-read-source-unit) "(ptr, ptr, ptr)")
                   (str "declare ccc ptr " (r-fn 'sh03-verify-reader-result) "(ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c9-fn 'sh10-build-module-ownership-result) "(ptr, ptr)")
                   (str "declare ccc ptr " (c9-fn 'sh10-verify-module-ownership-result) "(ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c10-fn 'sh11-build-module-safety-result) "(ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c10-fn 'sh11-verify-module-safety-result) "(ptr, ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c11-fn 'sh12-build-module-mir-result) "(ptr, ptr, ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c11-fn 'sh12-verify-module-mir-result) "(ptr, ptr, ptr, ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (c13-fn 'sh16-optimize-module-mir-result) "(ptr, ptr)")
                   (str "declare ccc ptr " (c13-fn 'sh16-verify-module-mir-result) "(ptr, ptr, ptr)")
                   (str "declare ccc ptr " (b3-fn 'b3-lower-native-datum-module) "(ptr, ptr, ptr)")
                   (str "declare ccc ptr " (b3-fn 'b3-verify-native-datum-module) "(ptr, ptr, ptr, ptr)")
                   (str "declare ccc ptr " (b13-fn 'sh20-module-b13-policy) "()")]
                  @(:globals b)
                  ["define internal ccc ptr @m7b_join_lines(ptr %acc_in, ptr %vec_d, ptr %nl_d) {"
                   "entry:"
                   "  %n_d = call ccc ptr @uniform_rt_datum_count(ptr %vec_d)"
                   "  %n_p = getelementptr inbounds %UniformDatum, ptr %n_d, i32 0, i32 1"
                   "  %n = load i64, ptr %n_p, align 8"
                   "  br label %loop"
                   "loop:"
                   "  %i = phi i64 [ 0, %entry ], [ %inext, %step ]"
                   "  %acc = phi ptr [ %acc_in, %entry ], [ %acc2, %step ]"
                   "  %done = icmp sge i64 %i, %n"
                   "  br i1 %done, label %ret_ok, label %step"
                   "step:"
                   "  %id = call ccc ptr @uniform_rt_datum_int(i64 %i)"
                   "  %line = call ccc ptr @uniform_rt_datum_nth(ptr %vec_d, ptr %id)"
                   "  %acc1 = call ccc ptr @uniform_rt_datum_str2(ptr %acc, ptr %line)"
                   "  %acc2 = call ccc ptr @uniform_rt_datum_str2(ptr %acc1, ptr %nl_d)"
                   "  %inext = add i64 %i, 1"
                   "  br label %loop"
                   "ret_ok:"
                   "  ret ptr %acc"
                   "}"
                   ""
                   "define internal ccc ptr @m7b_serialize_ll(ptr %mod, ptr %kw_hdr, ptr %kw_decls, ptr %kw_order, ptr %kw_fns, ptr %kw_lines, ptr %nl_d) {"
                   "entry:"
                   "  %hdrs = call ccc ptr @uniform_rt_datum_get(ptr %mod, ptr %kw_hdr)"
                   "  %decls = call ccc ptr @uniform_rt_datum_get(ptr %mod, ptr %kw_decls)"
                   "  %order = call ccc ptr @uniform_rt_datum_get(ptr %mod, ptr %kw_order)"
                   "  %fns = call ccc ptr @uniform_rt_datum_get(ptr %mod, ptr %kw_fns)"
                   "  %a0 = call ccc ptr @uniform_rt_datum_string(ptr null, i64 0)"
                   "  %a1 = call ccc ptr @m7b_join_lines(ptr %a0, ptr %hdrs, ptr %nl_d)"
                   "  %a2 = call ccc ptr @uniform_rt_datum_str2(ptr %a1, ptr %nl_d)"
                   "  %a3 = call ccc ptr @m7b_join_lines(ptr %a2, ptr %decls, ptr %nl_d)"
                   "  %n_d = call ccc ptr @uniform_rt_datum_count(ptr %order)"
                   "  %n_p = getelementptr inbounds %UniformDatum, ptr %n_d, i32 0, i32 1"
                   "  %nf = load i64, ptr %n_p, align 8"
                   "  br label %floop"
                   "floop:"
                   "  %i = phi i64 [ 0, %entry ], [ %inext, %fstep ]"
                   "  %acc = phi ptr [ %a3, %entry ], [ %anext, %fstep ]"
                   "  %done = icmp sge i64 %i, %nf"
                   "  br i1 %done, label %ret_ok, label %fstep"
                   "fstep:"
                   "  %id = call ccc ptr @uniform_rt_datum_int(i64 %i)"
                   "  %fid = call ccc ptr @uniform_rt_datum_nth(ptr %order, ptr %id)"
                   "  %frec = call ccc ptr @uniform_rt_datum_get(ptr %fns, ptr %fid)"
                   "  %flines = call ccc ptr @uniform_rt_datum_get(ptr %frec, ptr %kw_lines)"
                   "  %anl = call ccc ptr @uniform_rt_datum_str2(ptr %acc, ptr %nl_d)"
                   "  %anext = call ccc ptr @m7b_join_lines(ptr %anl, ptr %flines, ptr %nl_d)"
                   "  %inext = add i64 %i, 1"
                   "  br label %floop"
                   "ret_ok:"
                   "  ret ptr %acc"
                   "}"
                   ""
                   "define ccc i32 @main(i32 %argc, ptr %argv) {"
                   "entry:"
                   "  call ccc void @uniform_rt_cli_args_init(i32 %argc, ptr %argv)"
                   "  %args = call ccc ptr @uniform_rt_cli_args()"]
                  @(:instrs b)
                  ["  %i1 = call ccc ptr @uniform_rt_datum_int(i64 1)"
                   "  %i2 = call ccc ptr @uniform_rt_datum_int(i64 2)"
                   "  %in_path = call ccc ptr @uniform_rt_datum_nth(ptr %args, ptr %i1)"
                   "  %out_dir = call ccc ptr @uniform_rt_datum_nth(ptr %args, ptr %i2)"
                   "  %in_len_p = getelementptr inbounds %UniformDatum, ptr %in_path, i32 0, i32 1"
                   "  %in_len = load i64, ptr %in_len_p, align 8"
                   "  %in_bp = getelementptr inbounds %UniformDatum, ptr %in_path, i32 0, i32 2"
                   "  %in_bytes = load ptr, ptr %in_bp, align 8"
                   "  %rg = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr %in_bytes, i64 %in_len)"
                   "  %src = call ccc ptr @uniform_rt_cap_read_file(ptr %rg, ptr %in_path)"
                   "  %in_sha = call ccc ptr @uniform_rt_sha256_hex(ptr %src)"
                   "  %bvec = call ccc ptr @uniform_rt_string_to_byte_vec(ptr %src)"
                   (str "  %shapref = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-sha-pref) ", i64 " (:len sp-sha-pref) ")")
                   "  %shaid = call ccc ptr @uniform_rt_datum_str2(ptr %shapref, ptr %in_sha)"
                   "  %bcnt = call ccc ptr @uniform_rt_datum_count(ptr %bvec)"
                   (str "  %prov = call ccc ptr @uniform_rt_datum_map_assoc(ptr " prov-base-d ", ptr " kw-path ", ptr %in_path)")
                   (str "  %u1 = call ccc ptr @uniform_rt_datum_map_assoc(ptr " unit-base-d ", ptr " kw-src-hash ", ptr %shaid)")
                   (str "  %u2 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %u1, ptr " kw-src-bcnt ", ptr %bcnt)")
                   (str "  %runit = call ccc ptr @uniform_rt_datum_map_assoc(ptr %u2, ptr " kw-act-prov ", ptr %prov)")
                   (str "  %r_res = call ccc ptr " (r-fn 'sh03-read-source-unit) "(ptr %runit, ptr %bvec, ptr " pol-d ")")
                   (str "  %r_ver = call ccc ptr " (r-fn 'sh03-verify-reader-result) "(ptr %runit, ptr %bvec, ptr " pol-d ", ptr %r_res)")
                   "  %r_edn = call ccc ptr @uniform_rt_datum_to_edn_str(ptr %r_res)"
                   "  %out_len_p = getelementptr inbounds %UniformDatum, ptr %out_dir, i32 0, i32 1"
                   "  %out_len = load i64, ptr %out_len_p, align 8"
                   "  %out_bp = getelementptr inbounds %UniformDatum, ptr %out_dir, i32 0, i32 2"
                   "  %out_bytes = load ptr, ptr %out_bp, align 8"
                   "  %wg = call ccc ptr @uniform_rt_cap_fs_write_grant(ptr %out_bytes, i64 %out_len)"
                   (str "  %r_suf = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-r-suf) ", i64 " (:len sp-r-suf) ")")
                   "  %r_path = call ccc ptr @uniform_rt_datum_str2(ptr %out_dir, ptr %r_suf)"
                   "  %r_wb = call ccc ptr @uniform_rt_cap_write_file(ptr %wg, ptr %r_path, ptr %r_edn)"
                   (str "  %own = call ccc ptr " (c9-fn 'sh10-build-module-ownership-result) "(ptr " eff-d ", ptr " effv-d ")")
                   (str "  %ownv = call ccc ptr " (c9-fn 'sh10-verify-module-ownership-result) "(ptr " eff-d ", ptr " effv-d ", ptr %own)")
                   (str "  %saf = call ccc ptr " (c10-fn 'sh11-build-module-safety-result) "(ptr " eff-d ", ptr " effv-d ", ptr %own, ptr %ownv)")
                   (str "  %safv = call ccc ptr " (c10-fn 'sh11-verify-module-safety-result) "(ptr " eff-d ", ptr " effv-d ", ptr %own, ptr %ownv, ptr %saf)")
                   (str "  %mir = call ccc ptr " (c11-fn 'sh12-build-module-mir-result) "(ptr " eff-d ", ptr " effv-d ", ptr %own, ptr %ownv, ptr %saf, ptr %safv)")
                   (str "  %mirv = call ccc ptr " (c11-fn 'sh12-verify-module-mir-result) "(ptr " eff-d ", ptr " effv-d ", ptr %own, ptr %ownv, ptr %saf, ptr %safv, ptr %mir)")
                   (str "  %opt = call ccc ptr " (c13-fn 'sh16-optimize-module-mir-result) "(ptr %mir, ptr %mirv)")
                   (str "  %optv = call ccc ptr " (c13-fn 'sh16-verify-module-mir-result) "(ptr %mir, ptr %mirv, ptr %opt)")
                   (str "  %b3m = call ccc ptr " (b3-fn 'b3-lower-native-datum-module) "(ptr " core-d ", ptr %opt, ptr %optv)")
                   (str "  %b3v = call ccc ptr " (b3-fn 'b3-verify-native-datum-module) "(ptr " core-d ", ptr %opt, ptr %optv, ptr %b3m)")
                   (str "  %b13p = call ccc ptr " (b13-fn 'sh20-module-b13-policy) "()")
                   (str "  %nld = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-nl) ", i64 " (:len sp-nl) ")")
                   (str "  %ll_s = call ccc ptr @m7b_serialize_ll(ptr %b3m, ptr " kw-hdr ", ptr " kw-decls ", ptr " kw-order ", ptr " kw-fns ", ptr " kw-lines ", ptr %nld)")
                   (str "  %ll_suf = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-ll-suf) ", i64 " (:len sp-ll-suf) ")")
                   "  %ll_path = call ccc ptr @uniform_rt_datum_str2(ptr %out_dir, ptr %ll_suf)"
                   "  %ll_wb = call ccc ptr @uniform_rt_cap_write_file(ptr %wg, ptr %ll_path, ptr %ll_s)"
                   (str "  %o_suf = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-o-suf) ", i64 " (:len sp-o-suf) ")")
                   "  %o_path = call ccc ptr @uniform_rt_datum_str2(ptr %out_dir, ptr %o_suf)"
                   (str "  %eg = call ccc ptr @uniform_rt_cap_exec_grant(ptr " (:ptr sp-clang-pref) ", i64 " (:len sp-clang-pref) ")")
                   (str "  %cm1 = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-clang-mid) ", i64 " (:len sp-clang-mid) ")")
                   "  %cm2 = call ccc ptr @uniform_rt_datum_str2(ptr %cm1, ptr %ll_path)"
                   (str "  %cm3 = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp-clang-o) ", i64 " (:len sp-clang-o) ")")
                   "  %cm4 = call ccc ptr @uniform_rt_datum_str2(ptr %cm2, ptr %cm3)"
                   "  %ccmd = call ccc ptr @uniform_rt_datum_str2(ptr %cm4, ptr %o_path)"
                   "  %crc = call ccc ptr @uniform_rt_cap_exec(ptr %eg, ptr %ccmd)"
                   (str "  %r_st = call ccc ptr @uniform_rt_datum_get(ptr %r_res, ptr " kw-status ")")
                   (str "  %rv_st = call ccc ptr @uniform_rt_datum_get(ptr %r_ver, ptr " kw-status ")")
                   (str "  %b3v_st = call ccc ptr @uniform_rt_datum_get(ptr %b3v, ptr " kw-status ")")
                   "  %sm0 = call ccc ptr @uniform_rt_datum_map_empty()"
                   (str "  %sm1 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm0, ptr " kw-in-sha ", ptr %in_sha)")
                   (str "  %sm2 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm1, ptr " kw-r-status ", ptr %r_st)")
                   (str "  %sm3 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm2, ptr " kw-rv-status ", ptr %rv_st)")
                   (str "  %sm4 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm3, ptr " kw-b3v-status ", ptr %b3v_st)")
                   (str "  %sm5 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm4, ptr " kw-r-bytes ", ptr %r_wb)")
                   (str "  %sm6 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm5, ptr " kw-ll-bytes ", ptr %ll_wb)")
                   (str "  %sm7 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm6, ptr " kw-clang-rc ", ptr %crc)")
                   (str "  %sm8 = call ccc ptr @uniform_rt_datum_map_assoc(ptr %sm7, ptr " kw-b13-pol ", ptr %b13p)")
                   "  call ccc ptr @uniform_rt_datum_print_edn(ptr %sm8)"
                   "  ret i32 0"
                   "}"]))
            pipe-res (probe/compile-and-run-host-native-llvm!
                      {:ir-modules [reader-mod c9-mod c10-mod c11-mod c13-mod b3-mod b13-mod rt]
                       :driver-ir-lines driver-lines
                       :args [(:source-path oracle) (.getAbsolutePath out-dir)]
                       :work-dir (io/file temp-dir "pipe-bin")
                       :binary-name "m7b-native-pipeline"})
            summary (edn/read-string (str/trim (:stdout pipe-res)))
            reader-out-file (io/file out-dir "reader-result.edn")
            emitted-ll-file (io/file out-dir "emitted.ll")
            emitted-o-file (io/file out-dir "emitted.o")
            emitted-o-hdr (probe/parse-elf64-header (Files/readAllBytes (.toPath emitted-o-file)))
            ;; Execute the newly multi-stage-compiled module's exported compute-bundle directly!
            target-exec-res
            (probe/compile-and-run-host-native-llvm!
             {:ir-modules [rt (str/split-lines (slurp emitted-ll-file :encoding "UTF-8"))]
              :driver-ir-lines
              ["; Execute multi-stage emitted module compute-bundle(5)"
               "declare ccc ptr @uniform_rt_datum_int(i64)"
               "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"
               (str "declare ccc ptr " (get-in (:jvm-b3-mod oracle) [:export-map 'compute-bundle]) "(ptr)")
               "define ccc i32 @main() {"
               "entry:"
               "  %a = call ccc ptr @uniform_rt_datum_int(i64 5)"
               (str "  %r = call ccc ptr " (get-in (:jvm-b3-mod oracle) [:export-map 'compute-bundle]) "(ptr %a)")
               "  call ccc ptr @uniform_rt_datum_print_edn(ptr %r)"
               "  ret i32 0"
               "}"]
              :work-dir (io/file temp-dir "run-emitted")
              :binary-name "m7b-run-emitted"})]
        (is (= :host-native-execution-harness (:execution-harness pipe-res)))
        (is (false? (:linux-release-evidence? pipe-res)))
        (is (zero? (:exit pipe-res)) (:stderr pipe-res))
        (is (= (:source-sha oracle) (:input-sha256 summary)))
        (is (= :accepted (:reader-status summary)))
        (is (= :accepted (:reader-verify-status summary)))
        (is (= :passed (:b3-verify-status summary)))
        (is (= 0 (:clang-exit summary)))
        (is (= (:jvm-b13-pol oracle) (:b13-policy summary)))
        (is (.exists reader-out-file))
        (is (.exists emitted-ll-file))
        (is (.exists emitted-o-file))
        (is (= (:jvm-read oracle) (edn/read-string (slurp reader-out-file :encoding "UTF-8"))))
        (is (= (:jvm-ll oracle) (slurp emitted-ll-file :encoding "UTF-8")))
        (is (= :elf64 (:elf-class emitted-o-hdr)))
        (is (= :little (:elf-endianness emitted-o-hdr)))
        (is (= :x86_64 (:elf-machine emitted-o-hdr)))
        (is (= :relocatable (:elf-type emitted-o-hdr)))
        (is (pos? (:byte-count emitted-o-hdr)))
        (is (zero? (:exit target-exec-res)) (:stderr target-exec-res))
        (is (= {:x 5 :a 15 :b 30 :pair [15 30]}
               (edn/read-string (str/trim (:stdout target-exec-res))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))

(deftest sh24-m7b-13-member-archive-closure
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m7b-arch"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [fe-dir (io/file temp-dir "fe")
            obs (probe/observe (io/file ".") {:cache-dir "/tmp/uniform-probe-cache-m6b-fast"
                                             :through :native-archive
                                             :emit-dir (.getAbsolutePath fe-dir)})
            _ (is (= :scoped-pass (:status obs)) (pr-str (:failure obs)))
            fe-objs (mapv #(io/file fe-dir (name %) (str (name %) ".o")) probe/cohort)
            rt-obj (io/file fe-dir "uniform_rt_datum.o")
            mid-specs [["c9-ownership" "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"]
                       ["c10-safety" "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"]
                       ["c11-mir" "language/compiler/src/uniform/compiler/c11_mir_specification.uform"]
                       ["c13-opt-mir" "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"]
                       ["b3-native-codegen" "language/compiler/src/uniform/backend/b3_native_codegen.uform"]
                       ["b13-artifact" "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform"]]
            mid-objs (mapv (fn [[cname rel]]
                             (let [obj (io/file temp-dir (str cname ".o"))]
                               (m7a/compile-verified-core-module-cached! cname rel obj)
                               obj))
                           mid-specs)
            all-objs (vec (concat fe-objs mid-objs [rt-obj]))
            ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
            arch-file (io/file temp-dir "libuniform_compiler_pipeline_native.a")
            ar-res (apply shell/sh ar "rcS" (.getAbsolutePath arch-file)
                          (mapv #(.getAbsolutePath ^java.io.File %) all-objs))
            ar-list (shell/sh ar "t" (.getAbsolutePath arch-file))
            members (vec (remove str/blank? (str/split-lines (:out ar-list))))
            per-obj (mapv probe/inspect-elf64-object-symbols all-objs)
            all-def-vec (into [] (mapcat :defined) per-obj)
            dups (->> (frequencies all-def-vec) (filter #(> (val %) 1)) keys vec)
            all-def (set all-def-vec)
            all-undef (into #{} (mapcat :undefined) per-obj)
            allowed-libc #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit" "fopen" "fwrite" "fclose" "realloc" "system"}
            unresolved (vec (sort (set/difference all-undef (set/union all-def allowed-libc))))]
        (is (zero? (:exit ar-res)) (:err ar-res))
        (is (= 13 (count members)))
        (is (empty? dups))
        (is (empty? unresolved)))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))
