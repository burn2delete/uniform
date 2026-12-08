(ns uniform.self-hosting.sh25-m7a-middle-backend-and-self-codegen-native-test
  "Milestone 7A verification:
  1) Self-compilation and zero-JVM execution of b3_native_codegen.uform itself
     (lowering both b3-build-datum-runtime-llvm-module and b3-lower-native-datum-module
     + verifier with bit-for-bit Stage2 JVM EDN parity).
  2) Compilation and chained zero-JVM execution of middle-end and backend modules:
     c9 -> c10 -> c11 -> c13 -> b13 across a target module with exact Stage2 JVM EDN parity,
     plus M7A runtime semantics ((get str i), (str char), char?, number?, seq?, second,
     vec, subvec bounds trap exit 73) and B3-PASS/B1-INPUT negative checks.
  3) Full 13-member compiler pipeline native ELF64 archive closure in
     libuniform_compiler_pipeline_native.a (6 frontend + 6 middle-end/backend +
     uniform_rt_datum.o, 0 duplicate symbols, 0 unresolved non-libc symbols)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler-probe :as probe]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]))

(defn- stage2-plan-for [relative-path]
  (let [p (kernel-support/path relative-path)
        src (slurp p :encoding "UTF-8")
        emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! p :jvm))]
    (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter p src)))

(def ^:private b3-native-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/backend/b3_native_codegen.uform")))

(def ^:private c9-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform")))

(def ^:private c10-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform")))

(def ^:private c11-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/compiler/c11_mir_specification.uform")))

(def ^:private c13-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform")))

(def ^:private b13-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform")))

(defn- invoke-plan [plan engine fn-sym args]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine engine :compiler-artifact-plan? true}
   plan fn-sym args))

(def ^:private m7a-cache-dir "/tmp/uniform-m7a-cache")

(defn- file-sha256 [path]
  (bootstrap/sha256-bytes-hex (Files/readAllBytes (.toPath (io/file path)))))

(defn- compile-verified-core-module-cached!
  "Compile a Uniform module through C5 -> SH07 -> sh07-core-artifact-verification ->
  b3-lower-verified-core-datum-module -> b3-verify-verified-core-datum-module -> x86_64 ELF64 .o,
  using a compact SHA-256-keyed cache under /tmp/uniform-m7a-cache when present."
  [comp-name relative-path obj-file]
  (let [p (kernel-support/path relative-path)
        src-sha (file-sha256 p)
        b3-sha (file-sha256 (kernel-support/path "language/compiler/src/uniform/backend/b3_native_codegen.uform"))
        cache-file (io/file m7a-cache-dir (str comp-name "-" src-sha "-" b3-sha ".edn"))
        cached (when (.isFile cache-file)
                 (try
                   (let [entry (with-open [r (java.io.PushbackReader.
                                              (java.io.BufferedReader.
                                               (io/reader cache-file :encoding "UTF-8")
                                               65536))]
                                 (binding [*read-eval* false] (read r)))]
                     (when (and (map? entry)
                                (= src-sha (:source-sha entry))
                                (= b3-sha (:codegen-sha entry))
                                (map? (:mod entry))
                                (string? (:object-b64 entry)))
                       entry))
                   (catch Exception _ nil)))]
    (if cached
      (let [bs (.decode (java.util.Base64/getDecoder) ^String (:object-b64 cached))
            hdr (probe/parse-elf64-header bs)]
        (when-not (= :x86_64 (:elf-machine hdr))
          (throw (ex-info "Invalid cached M7A ELF64 header" {:component comp-name :header hdr})))
        (when-let [parent (.getParentFile (io/file obj-file))] (.mkdirs parent))
        (Files/write (.toPath (io/file obj-file)) bs (make-array java.nio.file.OpenOption 0))
        {:mod (:mod cached)
         :elf-record (assoc (:elf-record cached) :object-path (.getAbsolutePath (io/file obj-file)))})
      (let [rpath (kernel-support/path bootstrap/sh03-reader-source-relative-path)
            spath (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
            r-sha (file-sha256 rpath)
            s-sha (file-sha256 spath)
            core-cache-file (io/file m7a-cache-dir (str "core-" comp-name "-" src-sha "-" r-sha "-" s-sha ".edn"))
            cached-core (when (.isFile core-cache-file)
                          (try
                            (let [e (with-open [r (java.io.PushbackReader.
                                                   (java.io.BufferedReader.
                                                    (io/reader core-cache-file :encoding "UTF-8")
                                                    65536))]
                                      (binding [*read-eval* false] (read r)))]
                              (when (and (map? e)
                                         (= src-sha (:source-sha e))
                                         (= r-sha (:reader-sha e))
                                         (= s-sha (:syntax-sha e))
                                         (map? (:core e))
                                         (map? (:core-ver e)))
                                e))
                            (catch Exception _ nil)))
            {:keys [ca rep]}
            (if cached-core
              {:ca (:core cached-core) :rep (:core-ver cached-core)}
              (let [src (slurp p :encoding "UTF-8")
                    inv {:reader-source-path rpath
                         :authenticated-envelope-options {:source :development-current}
                         :syntax-source-selection
                         {:schema :uniform/sh04-development-syntax-selection-v1
                          :source-path spath}
                         :macro-source-mode :development-current}
                    c5 (bootstrap/compiler-c5-resolution-source-artifact
                        p src
                        {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
                        rpath inv)
                    core-outer (bootstrap/sh07-core-from-resolution-artifact c5 inv)
                    rep (bootstrap/sh07-core-artifact-verification core-outer inv)
                    ca (get-in core-outer [:uniform-core-boundary :canonical-core-artifact])]
                (.mkdirs (io/file m7a-cache-dir))
                (with-open [w (io/writer core-cache-file :encoding "UTF-8")]
                  (binding [*out* w *print-length* nil *print-level* nil *print-dup* false *print-meta* false *print-readably* true]
                    (pr {:source-sha src-sha :reader-sha r-sha :syntax-sha s-sha :core ca :core-ver rep})))
                {:ca ca :rep rep}))
            m (invoke-plan @b3-native-plan :sh25-m7a 'b3-lower-verified-core-datum-module [ca rep])
            v (invoke-plan @b3-native-plan :sh25-m7a 'b3-verify-verified-core-datum-module [ca rep m])
            _ (when-not (and (= :accepted (:status m)) (= :passed (:status v)))
                (throw (ex-info "Verified-core native lowering failed"
                                {:component comp-name :mod-status (:status m) :ver-status (:status v)
                                 :mod-diag (:diagnostics m) :ver-diag (:diagnostics v)})))
            elf (probe/emit-and-verify-elf64-object! m {:obj-file (io/file obj-file)})
            bs (Files/readAllBytes (.toPath (io/file obj-file)))
            b64 (.encodeToString (java.util.Base64/getEncoder) bs)]
        (.mkdirs (io/file m7a-cache-dir))
        (with-open [w (io/writer cache-file :encoding "UTF-8")]
          (binding [*out* w *print-length* nil *print-level* nil *print-dup* false *print-meta* false *print-readably* true]
            (pr {:source-sha src-sha
                 :codegen-sha b3-sha
                 :elf-record elf
                 :mod m
                 :object-b64 b64})))
        {:mod m :elf-record elf :core ca :core-ver rep}))))

(defn- compile-target-through-opt-mir [temp-dir]
  (let [c7-source-text (str "(ns uniform.m7a-c7-sample\n"
                            "  (:profile :meta)\n"
                            "  (:target :jvm)\n"
                            "  (:effects #{:memory/allocate})\n"
                            "  (:capabilities #{})\n"
                            "  (:safety :safe)\n"
                            "  (:exports [c7-step]))\n\n"
                            "(defn c7-step ^CompilerDatum [^CompilerDatum x]\n"
                            "  (let [a (exact-integer-add x 1)]\n"
                            "    (native-first-datum [{:x x :a a :v [a 2]}])))\n")
        c7-file (io/file temp-dir "m7a_c7_sample.uform")
        _ (spit c7-file c7-source-text :encoding "UTF-8")
        source-path (.getCanonicalPath c7-file)
        reader-path (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        syntax-path (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        inv {:reader-source-path reader-path
             :authenticated-envelope-options {:source :development-current}
             :syntax-source-selection
             {:schema :uniform/sh04-development-syntax-selection-v1
              :source-path syntax-path}
             :macro-source-mode :development-current}
        c5 (bootstrap/compiler-c5-resolution-source-artifact
            source-path c7-source-text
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
        owned (invoke-plan @c9-plan :sh25-m7a-t 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan @c9-plan :sh25-m7a-t 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan @c10-plan :sh25-m7a-t 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan @c10-plan :sh25-m7a-t 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan @c11-plan :sh25-m7a-t 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan @c11-plan :sh25-m7a-t 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan @c13-plan :sh25-m7a-t 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan @c13-plan :sh25-m7a-t 'sh16-verify-module-mir-result [mir mir-ver opt])
        builtins-text (str "(ns uniform.m7a-sample\n"
                           "  (:profile :meta)\n"
                           "  (:target :jvm)\n"
                           "  (:effects #{:memory/allocate})\n"
                           "  (:capabilities #{})\n"
                           "  (:safety :safe)\n"
                           "  (:exports [sample-ops bad-subvec]))\n\n"
                           "(defn sample-ops ^CompilerDatum [^CompilerDatum x]\n"
                           "  (let [v [10 20 30 40]\n"
                           "        sv (subvec v 1 3)\n"
                           "        sv2 (subvec v 2)\n"
                           "        s (vec (quote (:p :q)))\n"
                           "        ch (get \"abc\" 1)\n"
                           "        chs (str ch)]\n"
                           "    {:sv sv :sv2 sv2 :sec (second v) :s s :seq? (seq? (native-datum-list [1]))\n"
                           "     :char? (char? ch) :num? (number? 42) :ch ch :chs chs :x x}))\n\n"
                           "(defn bad-subvec ^CompilerDatum [^CompilerDatum v]\n"
                           "  (subvec v 1 99))\n")
        builtins-file (io/file temp-dir "m7a_sample.uform")
        _ (spit builtins-file builtins-text :encoding "UTF-8")
        builtins-path (.getCanonicalPath builtins-file)
        b-c5 (bootstrap/compiler-c5-resolution-source-artifact
              builtins-path builtins-text
              {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
              reader-path inv)
        b-core-outer (bootstrap/sh07-core-from-resolution-artifact b-c5 inv)
        b-report (bootstrap/sh07-core-artifact-verification b-core-outer inv)
        b-ca (get-in b-core-outer [:uniform-core-boundary :canonical-core-artifact])]
    {:core ca
     :core-ver report
     :effected effected
     :effect-ver effect-ver
     :owned owned
     :own-ver own-ver
     :safety safety
     :safety-ver safety-ver
     :mir mir
     :mir-ver mir-ver
     :opt opt
     :opt-ver opt-ver
     :builtins-core b-ca
     :builtins-core-ver b-report}))

(defn- llvm-c-escaped-bytes [^String s]
  (let [bs (.getBytes s StandardCharsets/UTF_8)
        sb (StringBuilder.)]
    (doseq [b bs]
      (let [u (bit-and (int b) 0xff)]
        (if (and (>= u 32) (<= u 126) (not= u 34) (not= u 92))
          (.append sb (char u))
          (.append sb (format "\\%02X" u)))))
    {:byte-len (alength bs) :escaped (str sb)}))

(defn- make-ir-builder []
  {:globals (atom []) :instrs (atom []) :str-pool (atom {}) :next-id (atom 0)})

(defn- fresh-reg [b prefix]
  (str "%" prefix "_" (swap! (:next-id b) inc)))

(defn- intern-c-bytes [b ^String s]
  (let [pool (:str-pool b)]
    (if-let [found (get @pool s)]
      found
      (let [{:keys [byte-len escaped]} (llvm-c-escaped-bytes s)
            gname (str "@.m7a_s_" (count @pool))
            decl (str gname " = private unnamed_addr constant [" (inc byte-len)
                      " x i8] c\"" escaped "\\00\"")]
        (swap! (:globals b) conj decl)
        (let [entry {:global gname :byte-len byte-len :arr-len (inc byte-len)}]
          (swap! pool assoc s entry)
          entry)))))

(defn- emit-instr! [b line]
  (swap! (:instrs b) conj (str "  " line)))

(defn- emit-str-ptr! [b ^String s]
  (let [{:keys [global byte-len arr-len]} (intern-c-bytes b s)
        gp (fresh-reg b "sp")]
    (emit-instr! b (str gp " = getelementptr inbounds [" arr-len " x i8], ptr " global ", i64 0, i64 0"))
    {:ptr gp :len byte-len}))

(defn- named-ident-text [v]
  (if-let [ns-s (namespace v)]
    (str ns-s "/" (name v))
    (name v)))

(defn- emit-edn->datum! [b v]
  (cond
    (nil? v)
    (let [r (fresh-reg b "nil")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_nil()"))
      r)

    (boolean? v)
    (let [r (fresh-reg b "bool")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_bool(i64 " (if v 1 0) ")"))
      r)

    (integer? v)
    (let [r (fresh-reg b "int")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_int(i64 " (long v) ")"))
      r)

    (char? v)
    (let [r (fresh-reg b "ch")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_char(i64 " (int v) ")"))
      r)

    (keyword? v)
    (let [{:keys [ptr len]} (emit-str-ptr! b (named-ident-text v))
          r (fresh-reg b "kw")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_keyword(ptr " ptr ", i64 " len ")"))
      r)

    (symbol? v)
    (let [{:keys [ptr len]} (emit-str-ptr! b (named-ident-text v))
          r (fresh-reg b "sym")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_symbol(ptr " ptr ", i64 " len ")"))
      r)

    (string? v)
    (let [{:keys [ptr len]} (emit-str-ptr! b v)
          r (fresh-reg b "str")]
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_string(ptr " ptr ", i64 " len ")"))
      r)

    (vector? v)
    (let [v0 (fresh-reg b "v")]
      (emit-instr! b (str v0 " = call ccc ptr @uniform_rt_datum_vec_empty()"))
      (reduce (fn [acc elem]
                (let [er (emit-edn->datum! b elem)
                      nxt (fresh-reg b "v")]
                  (emit-instr! b (str nxt " = call ccc ptr @uniform_rt_datum_conj(ptr " acc ", ptr " er ")"))
                  nxt))
              v0 v))

    (list? v)
    (let [l0 (fresh-reg b "l")]
      (emit-instr! b (str l0 " = call ccc ptr @uniform_rt_datum_list_empty()"))
      (reduce (fn [acc elem]
                (let [er (emit-edn->datum! b elem)
                      nxt (fresh-reg b "l")]
                  (emit-instr! b (str nxt " = call ccc ptr @uniform_rt_datum_conj(ptr " acc ", ptr " er ")"))
                  nxt))
              l0 (reverse v)))

    (set? v)
    (let [s0 (fresh-reg b "s")]
      (emit-instr! b (str s0 " = call ccc ptr @uniform_rt_datum_set_empty()"))
      (reduce (fn [acc elem]
                (let [er (emit-edn->datum! b elem)
                      nxt (fresh-reg b "s")]
                  (emit-instr! b (str nxt " = call ccc ptr @uniform_rt_datum_conj(ptr " acc ", ptr " er ")"))
                  nxt))
              s0 v))

    (map? v)
    (let [m0 (fresh-reg b "m")]
      (emit-instr! b (str m0 " = call ccc ptr @uniform_rt_datum_map_empty()"))
      (reduce (fn [acc [mk mv]]
                (let [kr (emit-edn->datum! b mk)
                      vr (emit-edn->datum! b mv)
                      nxt (fresh-reg b "m")]
                  (emit-instr! b (str nxt " = call ccc ptr @uniform_rt_datum_map_assoc(ptr " acc ", ptr " kr ", ptr " vr ")"))
                  nxt))
              m0 v))

    :else
    (throw (ex-info "Unsupported EDN value in M7A native driver builder" {:value v :class (class v)}))))

(def ^:private rt-driver-decls
  ["declare ccc ptr @uniform_rt_datum_nil()"
   "declare ccc ptr @uniform_rt_datum_bool(i64)"
   "declare ccc ptr @uniform_rt_datum_int(i64)"
   "declare ccc ptr @uniform_rt_datum_char(i64)"
   "declare ccc ptr @uniform_rt_datum_keyword(ptr, i64)"
   "declare ccc ptr @uniform_rt_datum_symbol(ptr, i64)"
   "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
   "declare ccc ptr @uniform_rt_datum_vec_empty()"
   "declare ccc ptr @uniform_rt_datum_list_empty()"
   "declare ccc ptr @uniform_rt_datum_set_empty()"
   "declare ccc ptr @uniform_rt_datum_map_empty()"
   "declare ccc ptr @uniform_rt_datum_conj(ptr, ptr)"
   "declare ccc ptr @uniform_rt_datum_map_assoc(ptr, ptr, ptr)"
   "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"])

(deftest sh25-m7a-self-compiled-backend-and-chained-middle-end-parity
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh25-m7a"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (invoke-plan @b3-native-plan :sh25-m7a-rt 'b3-build-datum-runtime-llvm-module [])
            rt-ver (invoke-plan @b3-native-plan :sh25-m7a-rt 'b3-verify-datum-runtime-llvm-module [rt])
            _ (is (= :accepted (:status rt)))
            _ (is (= :passed (:status rt-ver)))
            _ (is (= 84 (count (:exported-symbols rt))))

            target (compile-target-through-opt-mir temp-dir)
            mid-specs [["c9-ownership" "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"]
                       ["c10-safety" "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"]
                       ["c11-mir" "language/compiler/src/uniform/compiler/c11_mir_specification.uform"]
                       ["c13-opt-mir" "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"]
                       ["b3-native-codegen" "language/compiler/src/uniform/backend/b3_native_codegen.uform"]
                       ["b13-artifact" "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform"]]
            mid-compiled (into {}
                               (map (fn [[cname rel]]
                                      (let [obj (io/file temp-dir (str cname ".o"))]
                                        [cname (compile-verified-core-module-cached! cname rel obj)])))
                               mid-specs)
            b3-self-mod (get-in mid-compiled ["b3-native-codegen" :mod])
            c9-mod (get-in mid-compiled ["c9-ownership" :mod])
            c10-mod (get-in mid-compiled ["c10-safety" :mod])
            c11-mod (get-in mid-compiled ["c11-mir" :mod])
            c13-mod (get-in mid-compiled ["c13-opt-mir" :mod])
            b13-mod (get-in mid-compiled ["b13-artifact" :mod])]

        (testing "Part 1: Zero-JVM execution of self-compiled b3_native_codegen.uform matches Stage2 JVM"
          (let [exports (:export-map b3-self-mod)
                fn-sym (fn [n] (get exports (symbol (name n))))
                b (make-ir-builder)
                core-d (emit-edn->datum! b (:core target))
                opt-d (emit-edn->datum! b (:opt target))
                optv-d (emit-edn->datum! b (:opt-ver target))
                rt-r (fresh-reg b "rt")
                rtv-r (fresh-reg b "rtv")
                mod-r (fresh-reg b "mod")
                modv-r (fresh-reg b "modv")
                _ (emit-instr! b (str rt-r " = call ccc ptr " (fn-sym 'b3-build-datum-runtime-llvm-module) "()"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " rt-r ")"))
                _ (emit-instr! b (str rtv-r " = call ccc ptr " (fn-sym 'b3-verify-datum-runtime-llvm-module) "(ptr " rt-r ")"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " rtv-r ")"))
                _ (emit-instr! b (str mod-r " = call ccc ptr " (fn-sym 'b3-lower-native-datum-module) "(ptr " core-d ", ptr " opt-d ", ptr " optv-d ")"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " mod-r ")"))
                _ (emit-instr! b (str modv-r " = call ccc ptr " (fn-sym 'b3-verify-native-datum-module) "(ptr " core-d ", ptr " opt-d ", ptr " optv-d ", ptr " mod-r ")"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " modv-r ")"))
                driver-lines (vec (concat
                                   ["; M7A self-compiled b3_native_codegen driver"]
                                   rt-driver-decls
                                   [(str "declare ccc ptr " (fn-sym 'b3-build-datum-runtime-llvm-module) "()")
                                    (str "declare ccc ptr " (fn-sym 'b3-verify-datum-runtime-llvm-module) "(ptr)")
                                    (str "declare ccc ptr " (fn-sym 'b3-lower-native-datum-module) "(ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (fn-sym 'b3-verify-native-datum-module) "(ptr, ptr, ptr, ptr)")]
                                   @(:globals b)
                                   ["define ccc i32 @main() {" "entry:"]
                                   @(:instrs b)
                                   ["  ret i32 0" "}"]))
                exec-res (probe/compile-and-run-host-native-llvm!
                          {:ir-modules [b3-self-mod rt]
                           :driver-ir-lines driver-lines
                           :work-dir (io/file temp-dir "self-b3")
                           :binary-name "m7a-self-b3"})
                nat-vals (->> (str/split-lines (str/trimr (:stdout exec-res)))
                              (remove str/blank?)
                              (mapv edn/read-string))
                jvm-mod (invoke-plan @b3-native-plan :sh25-m7a-jvm 'b3-lower-native-datum-module
                                     [(:core target) (:opt target) (:opt-ver target)])
                jvm-mod-ver (invoke-plan @b3-native-plan :sh25-m7a-jvm 'b3-verify-native-datum-module
                                         [(:core target) (:opt target) (:opt-ver target) jvm-mod])]
            (is (= :accepted (:status (:opt target))) (pr-str (:diagnostics (:opt target))))
            (is (= :passed (:status (:opt-ver target))) (pr-str (:diagnostics (:opt-ver target))))
            (is (= :accepted (:status jvm-mod)) (pr-str (:diagnostics jvm-mod)))
            (is (= :passed (:status jvm-mod-ver)) (pr-str (:diagnostics jvm-mod-ver)))
            (is (= :host-native-execution-harness (:execution-harness exec-res)))
            (is (false? (:linux-release-evidence? exec-res)))
            (is (zero? (:exit exec-res)) (:stderr exec-res))
            (is (= 4 (count nat-vals)))
            (is (= rt (nth nat-vals 0)))
            (is (= rt-ver (nth nat-vals 1)))
            (is (= jvm-mod (nth nat-vals 2)))
            (is (= jvm-mod-ver (nth nat-vals 3)))))

        (testing "Part 2: Chained zero-JVM c9 -> c10 -> c11 -> c13 + b13 parity and M7A sample execution + subvec bounds trap"
          (let [c9-fn #(get-in c9-mod [:export-map (symbol (name %))])
                c10-fn #(get-in c10-mod [:export-map (symbol (name %))])
                c11-fn #(get-in c11-mod [:export-map (symbol (name %))])
                c13-fn #(get-in c13-mod [:export-map (symbol (name %))])
                b13-fn #(get-in b13-mod [:export-map (symbol (name %))])
                b (make-ir-builder)
                eff-d (emit-edn->datum! b (:effected target))
                effv-d (emit-edn->datum! b (:effect-ver target))
                own (fresh-reg b "own") ownv (fresh-reg b "ownv")
                saf (fresh-reg b "saf") safv (fresh-reg b "safv")
                mir (fresh-reg b "mir") mirv (fresh-reg b "mirv")
                opt (fresh-reg b "opt") optv (fresh-reg b "optv")
                b13pol (fresh-reg b "b13p")
                _ (emit-instr! b (str own " = call ccc ptr " (c9-fn 'sh10-build-module-ownership-result) "(ptr " eff-d ", ptr " effv-d ")"))
                _ (emit-instr! b (str ownv " = call ccc ptr " (c9-fn 'sh10-verify-module-ownership-result) "(ptr " eff-d ", ptr " effv-d ", ptr " own ")"))
                _ (emit-instr! b (str saf " = call ccc ptr " (c10-fn 'sh11-build-module-safety-result) "(ptr " eff-d ", ptr " effv-d ", ptr " own ", ptr " ownv ")"))
                _ (emit-instr! b (str safv " = call ccc ptr " (c10-fn 'sh11-verify-module-safety-result) "(ptr " eff-d ", ptr " effv-d ", ptr " own ", ptr " ownv ", ptr " saf ")"))
                _ (emit-instr! b (str mir " = call ccc ptr " (c11-fn 'sh12-build-module-mir-result) "(ptr " eff-d ", ptr " effv-d ", ptr " own ", ptr " ownv ", ptr " saf ", ptr " safv ")"))
                _ (emit-instr! b (str mirv " = call ccc ptr " (c11-fn 'sh12-verify-module-mir-result) "(ptr " eff-d ", ptr " effv-d ", ptr " own ", ptr " ownv ", ptr " saf ", ptr " safv ", ptr " mir ")"))
                _ (emit-instr! b (str opt " = call ccc ptr " (c13-fn 'sh16-optimize-module-mir-result) "(ptr " mir ", ptr " mirv ")"))
                _ (emit-instr! b (str optv " = call ccc ptr " (c13-fn 'sh16-verify-module-mir-result) "(ptr " mir ", ptr " mirv ", ptr " opt ")"))
                _ (emit-instr! b (str b13pol " = call ccc ptr " (b13-fn 'sh20-module-b13-policy) "()"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " opt ")"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " optv ")"))
                _ (emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " b13pol ")"))
                chain-driver (vec (concat
                                   ["; M7A chained zero-JVM c9->c10->c11->c13 + b13 driver"]
                                   rt-driver-decls
                                   [(str "declare ccc ptr " (c9-fn 'sh10-build-module-ownership-result) "(ptr, ptr)")
                                    (str "declare ccc ptr " (c9-fn 'sh10-verify-module-ownership-result) "(ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (c10-fn 'sh11-build-module-safety-result) "(ptr, ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (c10-fn 'sh11-verify-module-safety-result) "(ptr, ptr, ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (c11-fn 'sh12-build-module-mir-result) "(ptr, ptr, ptr, ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (c11-fn 'sh12-verify-module-mir-result) "(ptr, ptr, ptr, ptr, ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (c13-fn 'sh16-optimize-module-mir-result) "(ptr, ptr)")
                                    (str "declare ccc ptr " (c13-fn 'sh16-verify-module-mir-result) "(ptr, ptr, ptr)")
                                    (str "declare ccc ptr " (b13-fn 'sh20-module-b13-policy) "()")]
                                   @(:globals b)
                                   ["define ccc i32 @main() {" "entry:"]
                                   @(:instrs b)
                                   ["  ret i32 0" "}"]))
                chain-res (probe/compile-and-run-host-native-llvm!
                           {:ir-modules [c9-mod c10-mod c11-mod c13-mod b13-mod rt]
                            :driver-ir-lines chain-driver
                            :work-dir (io/file temp-dir "chain-mid")
                            :binary-name "m7a-chain-mid"})
                chain-vals (->> (str/split-lines (str/trimr (:stdout chain-res)))
                                (remove str/blank?)
                                (mapv edn/read-string))
                jvm-b13-pol (invoke-plan @b13-plan :sh25-m7a-jvm 'sh20-module-b13-policy [])
                target-mod (invoke-plan @b3-native-plan :sh25-m7a-t 'b3-lower-verified-core-datum-module
                                        [(:builtins-core target) (:builtins-core-ver target)])
                target-ver (invoke-plan @b3-native-plan :sh25-m7a-t 'b3-verify-verified-core-datum-module
                                        [(:builtins-core target) (:builtins-core-ver target) target-mod])
                _ (is (= :accepted (:status target-mod)) (pr-str (:diagnostics target-mod)))
                _ (is (= :passed (:status target-ver)) (pr-str (:diagnostics target-ver)))
                t-ok-res (probe/compile-and-run-host-native-llvm!
                          {:ir-modules [target-mod rt]
                           :driver-ir-lines
                           (concat rt-driver-decls
                                   [(str "declare ccc ptr " (get-in target-mod [:export-map 'sample-ops]) "(ptr)")
                                    "define ccc i32 @main() {"
                                    "entry:"
                                    "  %a = call ccc ptr @uniform_rt_datum_int(i64 9)"
                                    (str "  %r = call ccc ptr " (get-in target-mod [:export-map 'sample-ops]) "(ptr %a)")
                                    "  %p = call ccc ptr @uniform_rt_datum_print_edn(ptr %r)"
                                    "  ret i32 0"
                                    "}"])
                           :work-dir (io/file temp-dir "target-ok")
                           :binary-name "m7a-target-ok"})
                t-oob-res (probe/compile-and-run-host-native-llvm!
                           {:ir-modules [target-mod rt]
                            :driver-ir-lines
                            ["declare ccc ptr @uniform_rt_datum_vec_empty()"
                             (str "declare ccc ptr " (get-in target-mod [:export-map 'bad-subvec]) "(ptr)")
                             "define ccc i32 @main() {"
                             "entry:"
                             "  %v = call ccc ptr @uniform_rt_datum_vec_empty()"
                             (str "  %r = call ccc ptr " (get-in target-mod [:export-map 'bad-subvec]) "(ptr %v)")
                             "  ret i32 0"
                             "}"]
                            :work-dir (io/file temp-dir "target-oob")
                            :binary-name "m7a-target-oob"})]
            (is (zero? (:exit chain-res)) (:stderr chain-res))
            (is (= (:opt target) (nth chain-vals 0)))
            (is (= (:opt-ver target) (nth chain-vals 1)))
            (is (= jvm-b13-pol (nth chain-vals 2)))
            (is (zero? (:exit t-ok-res)) (:stderr t-ok-res))
            (is (= {:sv [20 30] :sv2 [30 40] :sec 20 :s [:p :q] :seq? true
                    :char? true :num? true :ch \b :chs "b" :x 9}
                   (edn/read-string (str/trim (:stdout t-ok-res)))))
            (is (= 73 (:exit t-oob-res)))
            (is (str/includes? (:stderr t-oob-res) "UNIFORM_TRAP: BOUNDS"))))

        (testing "Negative verified-core lowering rejects tampered candidate (B3-PASS) and unverified core (B1-INPUT)"
          (let [bad-core (assoc (:core target) :artifact-id "sha256:0000000000000000000000000000000000000000000000000000000000000000")
                unver (assoc (:core-ver target) :status :rejected)
                bad-in (invoke-plan @b3-native-plan :sh25-m7a-neg 'b3-verify-verified-core-datum-module
                                    [bad-core unver b3-self-mod])
                tampered (invoke-plan @b3-native-plan :sh25-m7a-neg 'b3-verify-verified-core-datum-module
                                      [(:core target) (:core-ver target)
                                       (assoc (invoke-plan @b3-native-plan :sh25-m7a-neg 'b3-lower-verified-core-datum-module
                                                           [(:core target) (:core-ver target)])
                                              :declaration-lines ["; tampered"])])]
            (is (= :rejected (:status bad-in)))
            (is (= "B1-INPUT" (get-in bad-in [:diagnostics 0 :rule])))
            (is (= :rejected (:status tampered)))
            (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule]))))))

      (testing "Part 3: 13-member complete compiler pipeline ELF64 archive closure"
        (let [fe-dir (io/file temp-dir "frontend-objs")
              obs (probe/observe (io/file ".") {:cache-dir "/tmp/uniform-probe-cache-m6b-fast"
                                                 :through :native-archive
                                                 :emit-dir (.getAbsolutePath fe-dir)})
              _ (is (= :scoped-pass (:status obs)) (pr-str (:failure obs)))
              fe-objs (mapv #(io/file fe-dir (name %) (str (name %) ".o")) probe/cohort)
              rt-obj (io/file fe-dir "uniform_rt_datum.o")
              mid-objs (mapv #(io/file temp-dir (str % ".o"))
                             ["c9-ownership" "c10-safety" "c11-mir" "c13-opt-mir" "b3-native-codegen" "b13-artifact"])
              all-objs (vec (concat fe-objs mid-objs [rt-obj]))
              ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
              archive-file (io/file temp-dir "libuniform_compiler_pipeline_native.a")
              ar-res (apply shell/sh ar "rcS" (.getAbsolutePath archive-file)
                            (mapv #(.getAbsolutePath ^java.io.File %) all-objs))
              ar-list (shell/sh ar "t" (.getAbsolutePath archive-file))
              members (vec (remove str/blank? (str/split-lines (:out ar-list))))
              per-obj (mapv probe/inspect-elf64-object-symbols all-objs)
              all-def-vec (into [] (mapcat :defined) per-obj)
              dups (->> (frequencies all-def-vec) (filter #(> (val %) 1)) keys vec)
              all-def (set all-def-vec)
              all-undef (into #{} (mapcat :undefined) per-obj)
              allowed-libc #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit"}
              unresolved (vec (sort (set/difference all-undef (set/union all-def allowed-libc))))]
          (is (zero? (:exit ar-res)) (:err ar-res))
          (is (= 13 (count members)))
          (is (empty? dups))
          (is (empty? unresolved))))

      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
