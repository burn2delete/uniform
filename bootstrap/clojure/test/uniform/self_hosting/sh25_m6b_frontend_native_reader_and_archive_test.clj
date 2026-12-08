(ns uniform.self-hosting.sh25-m6b-frontend-native-reader-and-archive-test
  "Milestone 6B verification:
  1) Zero-JVM host native execution of full bootstrap/uniform/src/uniform/bootstrap/reader.uform
     (281 functions + 22 module-level defs = 303 emitted functions) reading real .uform files
     via capability-checked native IO (@uniform_rt_cap_fs_read_grant -> @uniform_rt_cap_read_file
     -> @uniform_rt_string_to_byte_vec -> sh03-read-source-unit -> sh03-verify-reader-result),
     asserting exact EDN parity against Stage2 JVM on accepted & malformed sources plus
     capability enforcement trap exit 74.
  2) Full 6-module compiler frontend cohort native compilation and ELF64 static archive closure
     via compiler-probe :through :native-archive (libuniform_compiler_frontend_native.a with
     all 6 frontend modules + uniform_rt_datum.o, 0 duplicate symbols, 0 unresolved non-libc symbols)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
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

(def ^:private reader-plan
  (delay (stage2-plan-for "bootstrap/uniform/src/uniform/bootstrap/reader.uform")))

(defn- invoke-plan [plan engine fn-sym args]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine engine :compiler-artifact-plan? true}
   plan fn-sym args))

(defn- compile-file-through-opt-mir [relative-path]
  (let [source-path (kernel-support/path relative-path)
        source-text (slurp source-path :encoding "UTF-8")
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
        owned (invoke-plan @c9-plan :sh25-m6b-c9 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan @c9-plan :sh25-m6b-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan @c10-plan :sh25-m6b-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan @c10-plan :sh25-m6b-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan @c11-plan :sh25-m6b-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan @c11-plan :sh25-m6b-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan @c13-plan :sh25-m6b-c13 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan @c13-plan :sh25-m6b-c13 'sh16-verify-module-mir-result [mir mir-ver opt])]
    {:core ca
     :opt-mir opt
     :opt-mir-ver opt-ver}))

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
  {:globals (atom [])
   :instrs (atom [])
   :str-pool (atom {})
   :next-id (atom 0)})

(defn- fresh-reg [b prefix]
  (str "%" prefix "_" (swap! (:next-id b) inc)))

(defn- intern-c-bytes [b ^String s]
  (let [pool (:str-pool b)]
    (if-let [found (get @pool s)]
      found
      (let [{:keys [byte-len escaped]} (llvm-c-escaped-bytes s)
            gname (str "@.m6b_s_" (count @pool))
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
    (throw (ex-info "Unsupported EDN value in M6B native driver builder" {:value v}))))

(defn- source-unit-for-text [logical path ^String text]
  (let [bytes (.getBytes text StandardCharsets/UTF_8)]
    {:unit {:artifact :uniform/sh03-source-unit
            :schema-version 1
            :project-root-id (str "sha256:" (apply str (repeat 64 "0")))
            :logical-source-id logical
            :source-content-hash (str "sha256:" (bootstrap/sha256-bytes-hex bytes))
            :source-byte-count (alength bytes)
            :encoding :utf-8
            :actual-path-provenance {:path path :extension ".uform" :source-kind :uniform}}
     :bytes (mapv #(bit-and 255 %) bytes)
     :policy {:artifact :uniform/sh03-reader-policy
              :schema-version 1
              :retain-trivia true
              :enabled-reader-tags [[105 110 115 116] [117 117 105 100]]}}))

(defn- build-reader-cap-driver
  "Build LLVM IR driver that reads a real .uform file via capability grant -> read ->
  string_to_byte_vec and runs sh03-read-source-unit + sh03-verify-reader-result natively."
  [exports grant-prefix valid-path valid-unit bad-path bad-unit policy]
  (let [b (make-ir-builder)
        read-fn (get exports 'sh03-read-source-unit)
        ver-fn (get exports 'sh03-verify-reader-result)
        {gptr :ptr glen :len} (emit-str-ptr! b grant-prefix)
        grant-reg (fresh-reg b "grant")
        _ (emit-instr! b (str grant-reg " = call ccc ptr @uniform_rt_cap_fs_read_grant(ptr " gptr ", i64 " glen ")"))
        emit-case! (fn [file-path unit-map verify?]
                     (let [{pptr :ptr plen :len} (emit-str-ptr! b file-path)
                           path-d (fresh-reg b "pathd")
                           txt-d (fresh-reg b "txtd")
                           bvec-d (fresh-reg b "bvec")
                           unit-d (emit-edn->datum! b unit-map)
                           pol-d (emit-edn->datum! b policy)
                           res-d (fresh-reg b "rres")
                           p1-d (fresh-reg b "pr")]
                       (emit-instr! b (str path-d " = call ccc ptr @uniform_rt_datum_string(ptr " pptr ", i64 " plen ")"))
                       (emit-instr! b (str txt-d " = call ccc ptr @uniform_rt_cap_read_file(ptr " grant-reg ", ptr " path-d ")"))
                       (emit-instr! b (str bvec-d " = call ccc ptr @uniform_rt_string_to_byte_vec(ptr " txt-d ")"))
                       (emit-instr! b (str res-d " = call ccc ptr " read-fn "(ptr " unit-d ", ptr " bvec-d ", ptr " pol-d ")"))
                       (emit-instr! b (str p1-d " = call ccc ptr @uniform_rt_datum_print_edn(ptr " res-d ")"))
                       (when verify?
                         (let [ver-d (fresh-reg b "rver")
                               p2-d (fresh-reg b "pv")]
                           (emit-instr! b (str ver-d " = call ccc ptr " ver-fn "(ptr " unit-d ", ptr " bvec-d ", ptr " pol-d ", ptr " res-d ")"))
                           (emit-instr! b (str p2-d " = call ccc ptr @uniform_rt_datum_print_edn(ptr " ver-d ")"))))))]
    (emit-case! valid-path valid-unit true)
    (emit-case! bad-path bad-unit false)
    (vec
     (concat
      ["; M6B zero-JVM capability-checked native reader.uform driver"
       "declare ccc ptr @uniform_rt_datum_nil()"
       "declare ccc ptr @uniform_rt_datum_bool(i64)"
       "declare ccc ptr @uniform_rt_datum_int(i64)"
       "declare ccc ptr @uniform_rt_datum_keyword(ptr, i64)"
       "declare ccc ptr @uniform_rt_datum_symbol(ptr, i64)"
       "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
       "declare ccc ptr @uniform_rt_datum_vec_empty()"
       "declare ccc ptr @uniform_rt_datum_set_empty()"
       "declare ccc ptr @uniform_rt_datum_map_empty()"
       "declare ccc ptr @uniform_rt_datum_conj(ptr, ptr)"
       "declare ccc ptr @uniform_rt_datum_map_assoc(ptr, ptr, ptr)"
       "declare ccc ptr @uniform_rt_cap_fs_read_grant(ptr, i64)"
       "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
       "declare ccc ptr @uniform_rt_string_to_byte_vec(ptr)"
       "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"
       (str "declare ccc ptr " read-fn "(ptr, ptr, ptr)")
       (str "declare ccc ptr " ver-fn "(ptr, ptr, ptr, ptr)")]
      @(:globals b)
      ["define ccc i32 @main() {"
       "entry:"]
      @(:instrs b)
      ["  ret i32 0"
       "}"]))))

(deftest sh25-m6b-native-reader-zero-jvm-execution-and-capability-enforcement
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh25-m6b-reader"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [{:keys [core opt-mir opt-mir-ver]}
            (compile-file-through-opt-mir "bootstrap/uniform/src/uniform/bootstrap/reader.uform")
            rt (invoke-plan @b3-native-plan :sh25-m6b-rt 'b3-build-datum-runtime-llvm-module [])
            reader-mod (invoke-plan @b3-native-plan :sh25-m6b-reader 'b3-lower-native-datum-module [core opt-mir opt-mir-ver])
            reader-ver (invoke-plan @b3-native-plan :sh25-m6b-reader 'b3-verify-native-datum-module [core opt-mir opt-mir-ver reader-mod])
            valid-file (io/file temp-dir "sample_valid.uform")
            bad-file (io/file temp-dir "sample_bad.uform")
            valid-src "(ns m6b.sample (:profile :core) (:target :jvm) (:effects #{}) (:capabilities #{}) (:exports [id]))\n(defn id [x] {:v [1 :a \"ok\" x]})\n"
            bad-src "(defn broken [x\n"
            _ (spit valid-file valid-src :encoding "UTF-8")
            _ (spit bad-file bad-src :encoding "UTF-8")
            valid-path (.getCanonicalPath valid-file)
            bad-path (.getCanonicalPath bad-file)
            {v-unit :unit v-bytes :bytes pol :policy} (source-unit-for-text "m6b/sample_valid.uform" valid-path valid-src)
            {b-unit :unit b-bytes :bytes} (source-unit-for-text "m6b/sample_bad.uform" bad-path bad-src)
            jvm-valid-read (invoke-plan @reader-plan :sh25-m6b-jvm 'sh03-read-source-unit [v-unit v-bytes pol])
            jvm-valid-ver (invoke-plan @reader-plan :sh25-m6b-jvm 'sh03-verify-reader-result [v-unit v-bytes pol jvm-valid-read])
            jvm-bad-read (invoke-plan @reader-plan :sh25-m6b-jvm 'sh03-read-source-unit [b-unit b-bytes pol])
            driver-lines (build-reader-cap-driver (:export-map reader-mod)
                                                  (.getCanonicalPath temp-dir)
                                                  valid-path v-unit
                                                  bad-path b-unit
                                                  pol)
            exec-res (probe/compile-and-run-host-native-llvm!
                      {:ir-modules [reader-mod rt]
                       :driver-ir-lines driver-lines
                       :work-dir (io/file temp-dir "native-reader")
                       :binary-name "m6b-native-reader"})
            nat-lines (->> (str/split-lines (str/trimr (:stdout exec-res)))
                           (remove str/blank?)
                           vec)
            nat-vals (mapv edn/read-string nat-lines)]
        (is (= :accepted (:status reader-mod)) (pr-str (:diagnostics reader-mod)))
        (is (= :passed (:status reader-ver)) (pr-str (:diagnostics reader-ver)))
        (is (= 303 (count (:functions reader-mod))))
        (is (= 22 (:def-count reader-mod)))
        (is (<= 79 (count (:exported-symbols rt))))
        (is (= :host-native-execution-harness (:execution-harness exec-res)))
        (is (false? (:linux-release-evidence? exec-res)))
        (is (zero? (:exit exec-res)) (:stderr exec-res))
        (is (= 3 (count nat-vals)) (str "Expected 3 output lines; stderr=" (:stderr exec-res)))
        (is (= :accepted (:status (nth nat-vals 0))))
        (is (= jvm-valid-read (nth nat-vals 0)))
        (is (= :accepted (:status (nth nat-vals 1))))
        (is (= jvm-valid-ver (nth nat-vals 1)))
        (is (= :rejected (:status (nth nat-vals 2))))
        (is (= "C2-DELIMITER" (get-in (nth nat-vals 2) [:diagnostics 0 :id])))
        (is (= jvm-bad-read (nth nat-vals 2)))

        (testing "Missing capability grant traps with exit 74 before reading target file"
          (let [b (make-ir-builder)
                {pptr :ptr plen :len} (emit-str-ptr! b valid-path)
                cap-driver ["; M6B missing capability trap driver"
                            "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                            "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                            (first @(:globals b))
                            "define ccc i32 @main() {"
                            "entry:"
                            (str "  %p = getelementptr inbounds [" (inc plen) " x i8], ptr @.m6b_s_0, i64 0, i64 0")
                            (str "  %ps = call ccc ptr @uniform_rt_datum_string(ptr %p, i64 " plen ")")
                            "  %res = call ccc ptr @uniform_rt_cap_read_file(ptr null, ptr %ps)"
                            "  ret i32 0"
                            "}"]
                trap-res (probe/compile-and-run-host-native-llvm!
                          {:ir-modules [rt]
                           :driver-ir-lines cap-driver
                           :work-dir (io/file temp-dir "cap-trap")
                           :binary-name "m6b-cap-trap"})]
            (is (= 74 (:exit trap-res)))
            (is (str/includes? (:stderr trap-res) "UNIFORM_TRAP: CAPABILITY")))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))

(deftest sh25-m6b-full-6-module-frontend-native-archive-closure
  (let [emit-dir (.toFile (Files/createTempDirectory
                           "sh25-m6b-archive"
                           (make-array java.nio.file.attribute.FileAttribute 0)))
        cache-dir "/tmp/uniform-probe-cache-m6b-fast"]
    (try
      (let [obs (probe/observe (io/file ".") {:cache-dir cache-dir
                                             :through :native-archive
                                             :emit-dir (.getAbsolutePath emit-dir)})
            arch (:native-datum-archive obs)]
        (is (= :scoped-pass (:status obs)) (pr-str (:failure obs)))
        (is (= :native-archive (get-in obs [:route :through])))
        (is (= 6 (count (:completed obs))))
        (is (every? #(= :accepted (:status %)) (:completed obs)))
        (is (= :passed (:status arch)))
        (is (= 7 (:member-count arch)))
        (is (= 0 (:duplicate-symbol-count arch)))
        (is (= 0 (:unresolved-non-libc-symbol-count arch)))
        (is (.exists (io/file emit-dir "libuniform_compiler_frontend_native.a")))
        (is (.exists (io/file emit-dir "libuniform_rt_datum.a")))
        (is (.exists (io/file emit-dir "uniform_rt_datum.o")))
        (doseq [cid probe/cohort]
          (is (.exists (io/file emit-dir (name cid) (str (name cid) ".o"))))))
      (finally
        (doseq [f (reverse (file-seq emit-dir))]
          (.delete f))))))
