(ns uniform.self-hosting.sh24-m8b-full-native-source-to-elf-test
  "Milestone 8B verification:
  1) 109-export pure LLVM IR runtime: canonical EDN v1 + SHA-256 parity across 31 edge cases vs
     bootstrap/p15-s23-c11-mir-digest, codepoint/char/keyword/symbol decoders, growable realloc
     file read (> 65536 bytes), and capability datum-grant traps (exit 74).
  2) Self-hosted native driver native_driver.uform compiled through C5 -> SH07 ->
     b3-lower-verified-core-datum-module-with-imports -> Linux x86_64 ELF64 native_driver.o;
     17-member ELF64 archive closure (6 frontend + 3 semantic + 6 middle/backend +
     native_driver.o + uniform_rt_datum.o) with 0 duplicate symbols and 0 unresolved non-libc symbols;
     standalone host-linked uniform-nativec compiling raw .uform source -> emitted.ll + Linux x86_64
     ELF64 emitted.o with zero JVM precomputation and bit-for-bit Stage2 JVM execution parity under
     :host-native-execution-harness (:linux-release-evidence? false).
  3) Fail-closed standalone uniform-nativec rejections on malformed syntax, unresolved symbol, and
     invalid top-level / type-invalid inputs."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.compiler-probe :as probe]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]
            [uniform.self-hosting.sh25-m7a-middle-backend-and-self-codegen-native-test :as m7a]
            [uniform.self-hosting.sh25-m8a-semantic-closure-native-test :as m8a])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]))

(def ^:private m8b-cache-dir "/tmp/uniform-m8b-cache")
(def ^:private m8b-host-cache-dir "/tmp/uniform-m8b-host-cache")

(def ^:private allowed-libc-symbols
  #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit" "fopen" "fwrite" "fclose" "realloc" "system"})

(defn- file-sha256 [path]
  (bootstrap/sha256-bytes-hex (Files/readAllBytes (.toPath (io/file path)))))

(defn- str-sha256 [^String s]
  (bootstrap/sha256-bytes-hex (.getBytes s StandardCharsets/UTF_8)))

(defn- stream-edn! [f val]
  (when-let [p (.getParentFile (io/file f))]
    (.mkdirs p))
  (with-open [w (java.io.BufferedWriter. (io/writer (io/file f) :encoding "UTF-8") 65536)]
    (binding [*out* w *print-length* nil *print-level* nil *print-dup* false *print-meta* false *print-readably* true]
      (pr val))))

(defn- read-edn-file [f]
  (with-open [r (java.io.PushbackReader.
                 (java.io.BufferedReader. (io/reader (io/file f) :encoding "UTF-8") 65536))]
    (binding [*read-eval* false]
      (edn/read r))))

(defn- mod-ll-string [b3-mod]
  (let [sw (java.io.StringWriter.)]
    (probe/write-llvm-ir-lines! b3-mod sw)
    (str sw)))

(defn- c-escaped-bytes [^String s]
  (let [bs (.getBytes s StandardCharsets/UTF_8)
        sb (StringBuilder.)]
    (doseq [b bs]
      (let [u (bit-and (int b) 0xff)]
        (if (and (>= u 32) (<= u 126) (not= u 34) (not= u 92))
          (.append sb (char u))
          (.append sb (format "\\%02X" u)))))
    {:byte-len (alength bs) :escaped (str sb)}))

(defn- emit-str-ptr! [b instrs ^String s]
  (let [{:keys [byte-len escaped]} (c-escaped-bytes s)
        idx (swap! (:str-id b) inc)
        g (str "@.m8b_s_" idx)
        arr (inc byte-len)
        decl (str g " = private unnamed_addr constant [" arr " x i8] c\"" escaped "\\00\"")
        r (str "%sp_" idx)]
    (swap! (:globals b) conj decl)
    (swap! instrs conj (str "  " r " = getelementptr inbounds [" arr " x i8], ptr " g ", i64 0, i64 0"))
    {:ptr r :len byte-len}))

(defn- emit-datum! [b instrs v]
  (letfn [(reg [p] (str "%" p "_" (swap! (:reg-id b) inc)))]
    (cond
      (nil? v)
      (let [r (reg "nil")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_nil()"))
        r)

      (boolean? v)
      (let [r (reg "bool")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_bool(i64 " (if v 1 0) ")"))
        r)

      (integer? v)
      (let [r (reg "int")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_int(i64 " (long v) ")"))
        r)

      (ratio? v)
      (let [rn (reg "rn") rd (reg "rd") r (reg "rat")]
        (swap! instrs conj (str "  " rn " = call ccc ptr @uniform_rt_datum_int(i64 " (long (numerator v)) ")"))
        (swap! instrs conj (str "  " rd " = call ccc ptr @uniform_rt_datum_int(i64 " (long (denominator v)) ")"))
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_div(ptr " rn ", ptr " rd ")"))
        r)

      (char? v)
      (let [r (reg "ch")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_char(i64 " (int v) ")"))
        r)

      (string? v)
      (let [sp (emit-str-ptr! b instrs v)
            r (reg "str")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_string(ptr " (:ptr sp) ", i64 " (:len sp) ")"))
        r)

      (keyword? v)
      (let [s (if-let [ns-s (namespace v)] (str ns-s "/" (name v)) (name v))
            sp (emit-str-ptr! b instrs s)
            r (reg "kw")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_keyword(ptr " (:ptr sp) ", i64 " (:len sp) ")"))
        r)

      (symbol? v)
      (let [s (if-let [ns-s (namespace v)] (str ns-s "/" (name v)) (name v))
            sp (emit-str-ptr! b instrs s)
            r (reg "sym")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_symbol(ptr " (:ptr sp) ", i64 " (:len sp) ")"))
        r)

      (vector? v)
      (let [elems (mapv #(emit-datum! b instrs %) v)]
        (loop [i 0 acc (let [r0 (reg "v0")]
                         (swap! instrs conj (str "  " r0 " = call ccc ptr @uniform_rt_datum_vec_empty()"))
                         r0)]
          (if (= i (count elems))
            acc
            (let [r1 (reg "vc")]
              (swap! instrs conj (str "  " r1 " = call ccc ptr @uniform_rt_datum_conj(ptr " acc ", ptr " (nth elems i) ")"))
              (recur (inc i) r1)))))

      (seq? v)
      (let [vr (emit-datum! b instrs (vec v))
            l0 (reg "l0")
            lc (reg "lc")]
        (swap! instrs conj (str "  " l0 " = call ccc ptr @uniform_rt_datum_list_empty()"))
        (swap! instrs conj (str "  " lc " = call ccc ptr @uniform_rt_datum_list_prepend_vec(ptr " l0 ", ptr " vr ")"))
        lc)

      (map? v)
      (let [kvs (mapv (fn [[k val]] [(emit-datum! b instrs k) (emit-datum! b instrs val)]) v)]
        (loop [i 0 acc (let [r0 (reg "m0")]
                         (swap! instrs conj (str "  " r0 " = call ccc ptr @uniform_rt_datum_map_empty()"))
                         r0)]
          (if (= i (count kvs))
            acc
            (let [[kr vr] (nth kvs i)
                  r1 (reg "ma")]
              (swap! instrs conj (str "  " r1 " = call ccc ptr @uniform_rt_datum_map_assoc(ptr " acc ", ptr " kr ", ptr " vr ")"))
              (recur (inc i) r1)))))

      (set? v)
      (let [vr (emit-datum! b instrs (vec v))
            r (reg "set")]
        (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_to_set(ptr " vr ")"))
        r)

      :else
      (throw (ex-info "Unsupported M8B EDN sample datum" {:value v :type (type v)})))))

(deftest sh24-m8b-canonical-edn-sha256-and-datum-grants
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m8b-rt"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (m7a/invoke-plan @m7a/b3-native-plan :sh24-m8b-rt 'b3-build-datum-runtime-llvm-module [])
            rt-ver (m7a/invoke-plan @m7a/b3-native-plan :sh24-m8b-rt 'b3-verify-datum-runtime-llvm-module [rt])
            _ (is (= :accepted (:status rt)))
            _ (is (= :passed (:status rt-ver)))
            _ (is (= 109 (count (:exported-symbols rt))))
            rt-obj (io/file temp-dir "uniform_rt_datum.o")
            _ (probe/emit-and-verify-elf64-object!
               rt {:obj-file (.getAbsolutePath rt-obj)
                   :ir-file (.getAbsolutePath (io/file temp-dir "uniform_rt_datum.ll"))})
            rt-syms (probe/inspect-elf64-object-symbols rt-obj)
            non-libc (set/difference (:undefined rt-syms) allowed-libc-symbols)
            _ (is (empty? non-libc) {:non-libc non-libc})

            samples [nil true false 0 1 -42 1/2 3/4 -7/3
                     \a \space \tab \newline \return \backspace \formfeed \" \\ \u00e9 \u20ac
                     "" "a\"b\\c\nd\te\ff\bg\rh" "hi\n\u20ac\u20ac\ud83d\ude00"
                     [] [1 :a 'b] (list 1 2 :k) #{:b :a 1}
                     {:b 2 :a 1} {:u/a 1 :u/b 2} {'u/x 1 'u/y 2}
                     {:u/a 1 :v/b 2} {:u/a 1 :plain 2}
                     {:a [1 -2 true \c #{:x :y}] 'u/s {:n/p 1/3 :n/q "z"}}]
            large-text (apply str (repeat 2500 "uniform-m8b-realloc-payload-line\n"))
            large-file (io/file temp-dir "large-input.txt")
            _ (spit large-file large-text :encoding "UTF-8")
            b2 {:globals (atom []) :str-id (atom 0) :reg-id (atom 0)}
            ins2 (atom [])
            _ (doseq [v samples]
                (let [vr (emit-datum! b2 ins2 v)
                      es (str "%es_" (swap! (:reg-id b2) inc))
                      sh (str "%sh_" (swap! (:reg-id b2) inc))
                      p0 (str "%p0_" (swap! (:reg-id b2) inc))
                      p1 (str "%p1_" (swap! (:reg-id b2) inc))
                      p2 (str "%p2_" (swap! (:reg-id b2) inc))]
                  (swap! ins2 conj (str "  " es " = call ccc ptr @uniform_rt_datum_to_canonical_edn_str(ptr " vr ")"))
                  (swap! ins2 conj (str "  " sh " = call ccc ptr @uniform_rt_canonical_sha256_id(ptr " vr ")"))
                  (swap! ins2 conj (str "  " p0 " = call ccc ptr @uniform_rt_datum_vec_empty()"))
                  (swap! ins2 conj (str "  " p1 " = call ccc ptr @uniform_rt_datum_conj(ptr " p0 ", ptr " es ")"))
                  (swap! ins2 conj (str "  " p2 " = call ccc ptr @uniform_rt_datum_conj(ptr " p1 ", ptr " sh ")"))
                  (swap! ins2 conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " p2 ")"))))
            r-hi (emit-datum! b2 ins2 (vec (.toArray (.codePoints "hi\u20ac\ud83d\ude00"))))
            r-kw (emit-datum! b2 ins2 (vec (.toArray (.codePoints "ns.sub/kw-name"))))
            r-sym (emit-datum! b2 ins2 (vec (.toArray (.codePoints "ns.sub/sym-name"))))
            r-cp (emit-datum! b2 ins2 0x20ac)
            r-lf (emit-datum! b2 ins2 (.getAbsolutePath large-file))
            driver-ir (vec (concat
                            ["declare ccc ptr @uniform_rt_datum_nil()"
                             "declare ccc ptr @uniform_rt_datum_bool(i64)"
                             "declare ccc ptr @uniform_rt_datum_int(i64)"
                             "declare ccc ptr @uniform_rt_datum_div(ptr, ptr)"
                             "declare ccc ptr @uniform_rt_datum_char(i64)"
                             "declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                             "declare ccc ptr @uniform_rt_datum_keyword(ptr, i64)"
                             "declare ccc ptr @uniform_rt_datum_symbol(ptr, i64)"
                             "declare ccc ptr @uniform_rt_datum_vec_empty()"
                             "declare ccc ptr @uniform_rt_datum_list_empty()"
                             "declare ccc ptr @uniform_rt_datum_list_prepend_vec(ptr, ptr)"
                             "declare ccc ptr @uniform_rt_datum_map_empty()"
                             "declare ccc ptr @uniform_rt_datum_map_assoc(ptr, ptr, ptr)"
                             "declare ccc ptr @uniform_rt_datum_to_set(ptr)"
                             "declare ccc ptr @uniform_rt_datum_conj(ptr, ptr)"
                             "declare ccc ptr @uniform_rt_datum_to_canonical_edn_str(ptr)"
                             "declare ccc ptr @uniform_rt_canonical_sha256_id(ptr)"
                             "declare ccc ptr @uniform_rt_codepoints_to_str(ptr)"
                             "declare ccc ptr @uniform_rt_codepoints_to_keyword(ptr)"
                             "declare ccc ptr @uniform_rt_codepoints_to_symbol(ptr)"
                             "declare ccc ptr @uniform_rt_codepoint_to_char(ptr)"
                             "declare ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr)"
                             "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                             "declare ccc ptr @uniform_rt_sha256_hex(ptr)"
                             "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"]
                            @(:globals b2)
                            ["define ccc i32 @main() {"
                             "entry:"]
                            @ins2
                            [(str "  %cs = call ccc ptr @uniform_rt_codepoints_to_str(ptr " r-hi ")")
                             (str "  %ck = call ccc ptr @uniform_rt_codepoints_to_keyword(ptr " r-kw ")")
                             (str "  %cy = call ccc ptr @uniform_rt_codepoints_to_symbol(ptr " r-sym ")")
                             (str "  %cc = call ccc ptr @uniform_rt_codepoint_to_char(ptr " r-cp ")")
                             (str "  %rg = call ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr " r-lf ")")
                             (str "  %lc = call ccc ptr @uniform_rt_cap_read_file(ptr %rg, ptr " r-lf ")")
                             "  %lh = call ccc ptr @uniform_rt_sha256_hex(ptr %lc)"
                             "  %cpv0 = call ccc ptr @uniform_rt_datum_vec_empty()"
                             "  %cpv1 = call ccc ptr @uniform_rt_datum_conj(ptr %cpv0, ptr %cs)"
                             "  %cpv2 = call ccc ptr @uniform_rt_datum_conj(ptr %cpv1, ptr %ck)"
                             "  %cpv3 = call ccc ptr @uniform_rt_datum_conj(ptr %cpv2, ptr %cy)"
                             "  %cpv4 = call ccc ptr @uniform_rt_datum_conj(ptr %cpv3, ptr %cc)"
                             "  %cpv5 = call ccc ptr @uniform_rt_datum_conj(ptr %cpv4, ptr %lh)"
                             "  call ccc ptr @uniform_rt_datum_print_edn(ptr %cpv5)"
                             "  ret i32 0"
                             "}"]))
            res (probe/compile-and-run-host-native-llvm!
                 {:ir-modules [rt]
                  :driver-ir-lines driver-ir
                  :work-dir (io/file temp-dir "rt-check")
                  :binary-name "m8b-rt-check"})
            _ (is (= :host-native-execution-harness (:execution-harness res)))
            _ (is (false? (:linux-release-evidence? res)))
            _ (is (zero? (:exit res)) (:stderr res))
            out-lines (vec (remove str/blank? (str/split-lines (:stdout res))))
            _ (is (= (inc (count samples)) (count out-lines)))
            parsed (mapv edn/read-string out-lines)]
        (dotimes [i (count samples)]
          (let [v (nth samples i)
                [got-edn got-sha] (nth parsed i)
                exp-sha (bootstrap/p15-s23-c11-mir-digest v)]
            (is (= exp-sha got-sha) {:index i :sample v :got-edn got-edn})
            (is (= exp-sha (str "sha256:" (str-sha256 got-edn))) {:index i :sample v :got-edn got-edn})))
        (let [tail-v (last parsed)]
          (is (= ["hi\u20ac\ud83d\ude00" :ns.sub/kw-name 'ns.sub/sym-name \u20ac (str-sha256 large-text)]
                 tail-v)))

        (testing "Datum capability grant wrappers trap (exit 74) on invalid grant type and unauthorized path"
          (doseq [[label ir]
                  [["non-string-grant-arg"
                    ["declare ccc ptr @uniform_rt_datum_int(i64)"
                     "declare ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr)"
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %i = call ccc ptr @uniform_rt_datum_int(i64 42)"
                     "  call ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr %i)"
                     "  ret i32 0" "}"]]
                   ["unauthorized-read-path"
                    ["declare ccc ptr @uniform_rt_datum_string(ptr, i64)"
                     "declare ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr)"
                     "declare ccc ptr @uniform_rt_cap_read_file(ptr, ptr)"
                     "@.p = private unnamed_addr constant [10 x i8] c\"/tmp/ok-a\\00\""
                     "@.q = private unnamed_addr constant [10 x i8] c\"/tmp/no-b\\00\""
                     "define ccc i32 @main() {"
                     "entry:"
                     "  %pp = getelementptr inbounds [10 x i8], ptr @.p, i64 0, i64 0"
                     "  %qp = getelementptr inbounds [10 x i8], ptr @.q, i64 0, i64 0"
                     "  %ps = call ccc ptr @uniform_rt_datum_string(ptr %pp, i64 9)"
                     "  %qs = call ccc ptr @uniform_rt_datum_string(ptr %qp, i64 9)"
                     "  %g = call ccc ptr @uniform_rt_datum_cap_fs_read_grant(ptr %ps)"
                     "  call ccc ptr @uniform_rt_cap_read_file(ptr %g, ptr %qs)"
                     "  ret i32 0" "}"]]]]
            (let [r (probe/compile-and-run-host-native-llvm!
                     {:ir-modules [rt]
                      :driver-ir-lines ir
                      :work-dir (io/file temp-dir label)
                      :binary-name label})]
              (is (= 74 (:exit r)) label)
              (is (str/includes? (:stderr r) "UNIFORM_TRAP: CAPABILITY") label)))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))

(defn- module-import-entries [mod alias-str full-ns]
  (reduce (fn [acc frec]
            (let [dname (name (:definition-name frec))
                  entry {:symbol (:llvm-symbol frec) :arity (:arity frec)}]
              (assoc acc
                     (str alias-str "/" dname) entry
                     (str full-ns "/" dname) entry)))
          {}
          (vals (:functions mod))))

(defn- clang-path []
  (if (.canExecute (io/file "/usr/bin/clang")) "/usr/bin/clang" "clang"))

(defn- compile-host-obj-cached! [comp-name ll-text]
  (let [clang (clang-path)
        sha (str-sha256 ll-text)
        _ (.mkdirs (io/file m8b-host-cache-dir))
        obj-file (io/file m8b-host-cache-dir (str comp-name "-" sha ".o"))]
    (when-not (.isFile obj-file)
      (let [ll-file (io/file m8b-host-cache-dir (str comp-name "-" sha ".ll"))
            _ (spit ll-file ll-text :encoding "UTF-8")
            res (shell/sh clang "-x" "ir" "-O1" "-Wno-override-module" "-c"
                          (.getAbsolutePath ll-file) "-o" (.getAbsolutePath obj-file))]
        (when-not (zero? (:exit res))
          (throw (ex-info (str "Host clang -O1 failed for " comp-name)
                          {:exit (:exit res) :err (:err res)})))))
    obj-file))

(defn- build-nativec-bundle!
  "Compiles all 15 compiler modules + native_driver.uform + uniform_rt_datum (17 modules),
  verifies the 17-member Linux x86_64 ELF64 archive closure, and links the standalone
  host executable uniform-nativec into bin-dir (with per-module -O1 host .o caching)."
  [work-dir]
  (let [fe-dir (io/file work-dir "frontend-probe")
        _ (.mkdirs fe-dir)
        obs (probe/observe (kernel-support/path ".")
                           {:through :native-archive
                            :cache-dir "/tmp/uniform-probe-cache-m6b-fast"
                            :emit-dir (.getAbsolutePath fe-dir)})
        _ (when-not (= :scoped-pass (:status obs))
            (throw (ex-info "Frontend probe archive failed" {:obs obs})))
        fe-extract (io/file work-dir "fe-objs")
        _ (.mkdirs fe-extract)
        ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
        _ (shell/sh ar "x" (.getAbsolutePath (io/file fe-dir "libuniform_compiler_frontend_native.a"))
                    :dir fe-extract)
        fe-elf-objs (vec (sort-by #(.getName ^java.io.File %)
                                  (filter #(and (.endsWith (.getName ^java.io.File %) ".o")
                                                (not= "uniform_rt_datum.o" (.getName ^java.io.File %)))
                                          (.listFiles fe-extract))))

        ;; Compile 6 frontend modules via m7a cached builder to obtain :mod (:functions arities + LLVM IR)
        fe-specs [["reader" "uniform.bootstrap.reader" "bootstrap/uniform/src/uniform/bootstrap/reader.uform"]
                  ["syntax" "uniform.bootstrap.syntax" "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"]
                  ["macro" "uniform.macro" "language/compiler/src/uniform/macro.uform"]
                  ["resolution" "uniform.resolution" "language/compiler/src/uniform/resolution.uform"]
                  ["checked-core" "uniform.checked-core" "language/compiler/src/uniform/checked_core.uform"]
                  ["envelope" "uniform.compiler.authenticated-envelope" "language/compiler/src/uniform/compiler/authenticated_envelope.uform"]]
        fe-recs (mapv (fn [[al ns-s rel]]
                        (let [o (io/file work-dir (str "fe-" al ".o"))
                              r (m7a/compile-verified-core-module-cached! (str "m8b-fe-" al) rel o)]
                          (assoc r :alias al :ns-str ns-s :rel rel)))
                      fe-specs)

        effects-rec (m8a/compile-effects-cached!)
        c8-rec (m8a/compile-c8-cached! effects-rec)
        c7-rec (m8a/compile-c7-cached!)
        sem-recs [(assoc c7-rec :alias "c7" :ns-str "uniform.compiler.c7-type-checker-engine"
                         :rel "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform")
                  (assoc effects-rec :alias "effects" :ns-str "uniform.effects"
                         :rel "language/compiler/src/uniform/effects.uform")
                  (assoc c8-rec :alias "c8" :ns-str "uniform.compiler.c8-effect-checker-engine"
                         :rel "language/compiler/src/uniform/compiler/c8_effect_checker_engine.uform")]
        sem-elf-objs (mapv #(io/file (:obj-path %)) [c7-rec effects-rec c8-rec])

        mid-specs [["c9" "uniform.compiler.c9-ownership-checker-engine" "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"]
                   ["c10" "uniform.compiler.c10-safety-analysis-pipeline" "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"]
                   ["c11" "uniform.compiler.c11-mir-specification" "language/compiler/src/uniform/compiler/c11_mir_specification.uform"]
                   ["c13" "uniform.compiler.c13-mir-optimization-passes" "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"]
                   ["b3" "uniform.backend.b3-native-codegen" "language/compiler/src/uniform/backend/b3_native_codegen.uform"]
                   ["b13" "uniform.backend.b13-artifact-emission-and-provenance" "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform"]]
        mid-elf-dir (io/file work-dir "mid-objs")
        _ (.mkdirs mid-elf-dir)
        mid-recs (mapv (fn [[al ns-s rel]]
                         (let [o (io/file mid-elf-dir (str al ".o"))
                               r (m7a/compile-verified-core-module-cached! (str "m8b-mid-" al) rel o)]
                           (assoc r :alias al :ns-str ns-s :rel rel :obj-file o)))
                       mid-specs)
        mid-elf-objs (mapv :obj-file mid-recs)

        all-14-imported (vec (concat fe-recs [(nth sem-recs 0) (nth sem-recs 2)] mid-recs))
        import-exports (reduce (fn [acc rec]
                                 (merge acc (module-import-entries (:mod rec) (:alias rec) (:ns-str rec))))
                               {}
                               all-14-imported)

        ;; Compile native_driver.uform through C5 -> SH07 (cached Tier 1) -> B3-with-imports -> ELF64
        nd-rel "language/compiler/src/uniform/backend/native_driver.uform"
        nd-path (kernel-support/path nd-rel)
        nd-src (slurp nd-path :encoding "UTF-8")
        nd-sha (str-sha256 nd-src)
        rpath (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        spath (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")
        r-sha (file-sha256 rpath)
        s-sha (file-sha256 spath)
        b3-sha (file-sha256 (kernel-support/path "language/compiler/src/uniform/backend/b3_native_codegen.uform"))
        imps-sha (str-sha256 (pr-str import-exports))
        _ (.mkdirs (io/file m8b-cache-dir))
        t1-file (io/file m8b-cache-dir (str "nd-core-" nd-sha "-" r-sha "-" s-sha ".edn"))
        {:keys [ca rep]}
        (if (.isFile t1-file)
          (read-edn-file t1-file)
          (let [inv {:reader-source-path rpath
                     :authenticated-envelope-options {:source :development-current}
                     :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                               :source-path spath}
                     :macro-source-mode :development-current}
                stub-dir (io/file work-dir "nd-c5-stubs")
                _ (.mkdirs stub-dir)
                mod-arts (mapv (fn [{:keys [alias rel]}]
                                 (let [txt (slurp (kernel-support/path rel) :encoding "UTF-8")
                                       ns-form (edn/read-string txt)
                                       mod-sym (second ns-form)
                                       exps (some #(when (and (seq? %) (= :exports (first %))) (second %)) (drop 2 ns-form))
                                       ssrc (str "(ns " mod-sym " (:profile :meta) (:target :jvm) (:exports " (pr-str exps) ") (:effects #{}) (:capabilities #{}) (:safety :safe))\n"
                                                 (apply str (for [e exps] (str "(defn " e " [x] x)\n"))))
                                       f (io/file stub-dir (str alias ".uform"))
                                       _ (spit f ssrc :encoding "UTF-8")]
                                   (bootstrap/compiler-c5-resolution-source-artifact
                                    (.getCanonicalPath f) ssrc
                                    {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
                                    rpath inv)))
                               all-14-imported)
                c5 (bootstrap/compiler-c5-resolution-source-artifact
                    nd-path nd-src
                    {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts mod-arts}
                    rpath inv)
                core-outer (bootstrap/sh07-core-from-resolution-artifact c5 inv)
                rep (bootstrap/sh07-core-artifact-verification core-outer inv)
                _ (when-not (= :passed (:status rep))
                    (throw (ex-info "native_driver SH07 verification failed" {:rep rep})))
                ca (get-in core-outer [:uniform-core-boundary :canonical-core-artifact])]
            (stream-edn! t1-file {:ca ca :rep rep})
            {:ca ca :rep rep}))

        t2-file (io/file m8b-cache-dir (str "nd-b3-" nd-sha "-" b3-sha "-" imps-sha ".edn"))
        nd-mod (if (.isFile t2-file)
                 (:mod (read-edn-file t2-file))
                 (let [m (m7a/invoke-plan @m7a/b3-native-plan :sh24-m8b-nd
                                          'b3-lower-verified-core-datum-module-with-imports
                                          [ca rep import-exports])
                       v (m7a/invoke-plan @m7a/b3-native-plan :sh24-m8b-nd
                                          'b3-verify-verified-core-datum-module-with-imports
                                          [ca rep import-exports m])]
                   (when-not (and (= :accepted (:status m)) (= :passed (:status v)))
                     (throw (ex-info "native_driver B3 lowering/verification failed"
                                     {:mod-status (:status m) :mod-diags (:diagnostics m)
                                      :ver-status (:status v) :ver-diags (:diagnostics v)})))
                   (stream-edn! t2-file {:mod m})
                   m))

        nd-obj (io/file work-dir "native_driver.o")
        nd-ll-file (io/file work-dir "native_driver.ll")
        _ (probe/emit-and-verify-elf64-object!
           nd-mod {:obj-file (.getAbsolutePath nd-obj)
                   :ir-file (.getAbsolutePath nd-ll-file)})

        rt (m7a/invoke-plan @m7a/b3-native-plan :sh24-m8b-rt 'b3-build-datum-runtime-llvm-module [])
        rt-obj (io/file work-dir "uniform_rt_datum.o")
        _ (probe/emit-and-verify-elf64-object!
           rt {:obj-file (.getAbsolutePath rt-obj)
               :ir-file (.getAbsolutePath (io/file work-dir "uniform_rt_datum.ll"))})

        all-17-elf-objs (vec (concat fe-elf-objs sem-elf-objs mid-elf-objs [nd-obj rt-obj]))
        archive-file (io/file work-dir "libuniform_compiler_full_native_m8b.a")
        ar-res (apply shell/sh ar "rcS" (.getAbsolutePath archive-file)
                      (mapv #(.getAbsolutePath ^java.io.File %) all-17-elf-objs))
        _ (when-not (zero? (:exit ar-res))
            (throw (ex-info "ar failed for 17-member archive" ar-res)))
        ar-members (vec (remove str/blank? (str/split-lines (:out (shell/sh ar "t" (.getAbsolutePath archive-file))))))
        per-obj (mapv #(probe/inspect-elf64-object-symbols %) all-17-elf-objs)
        all-def-vec (into [] (mapcat :defined) per-obj)
        dups (->> (frequencies all-def-vec) (filter #(> (val %) 1)) keys vec sort)
        all-def (set all-def-vec)
        all-undef (into #{} (mapcat :undefined) per-obj)
        unresolved (vec (sort (set/difference all-undef (set/union all-def allowed-libc-symbols))))

        ;; Host-native -O1 object cache & link uniform-nativec
        nd-main-sym (get-in nd-mod [:export-map 'native-driver-main])
        trampoline-ir (str/join "\n"
                                ["declare ccc void @uniform_rt_cli_args_init(i32, ptr)"
                                 "declare ccc i64 @uniform_rt_require_int(ptr)"
                                 (str "declare ccc ptr " nd-main-sym "()")
                                 "define ccc i32 @main(i32 %argc, ptr %argv) {"
                                 "entry:"
                                 "  call ccc void @uniform_rt_cli_args_init(i32 %argc, ptr %argv)"
                                 (str "  %res = call ccc ptr " nd-main-sym "()")
                                 "  %rc64 = call ccc i64 @uniform_rt_require_int(ptr %res)"
                                 "  %rc32 = trunc i64 %rc64 to i32"
                                 "  ret i32 %rc32"
                                 "}"
                                 ""])
        host-objs
        (vec
         (concat
          [(compile-host-obj-cached! "uniform_rt_datum" (mod-ll-string rt))]
          (mapv (fn [rec]
                  (compile-host-obj-cached! (str "fe_" (:alias rec)) (mod-ll-string (:mod rec))))
                fe-recs)
          (mapv (fn [rec]
                  (compile-host-obj-cached! (str "sem_" (:alias rec)) (mod-ll-string (:mod rec))))
                sem-recs)
          (mapv (fn [rec]
                  (compile-host-obj-cached! (str "mid_" (:alias rec)) (mod-ll-string (:mod rec))))
                mid-recs)
          [(compile-host-obj-cached! "native_driver" (mod-ll-string nd-mod))
           (compile-host-obj-cached! "m8b_trampoline" trampoline-ir)]))
        nativec-bin (io/file work-dir "uniform-nativec")
        link-cmd (into [(clang-path) "-o" (.getAbsolutePath nativec-bin)]
                       (mapv #(.getAbsolutePath ^java.io.File %) host-objs))
        link-res (apply shell/sh link-cmd)
        _ (when-not (zero? (:exit link-res))
            (throw (ex-info "Host uniform-nativec link failed"
                            {:exit (:exit link-res) :err (:err link-res)})))]
    {:rt rt
     :archive-members ar-members
     :archive-duplicates dups
     :archive-unresolved unresolved
     :nativec-bin nativec-bin
     :nd-mod nd-mod}))

(defonce ^:private cached-nativec-bundle (atom nil))

(defn- get-nativec-bundle! []
  (or @cached-nativec-bundle
      (let [bundle-dir (io/file m8b-cache-dir "bundle-work")
            _ (.mkdirs bundle-dir)
            b (build-nativec-bundle! bundle-dir)]
        (reset! cached-nativec-bundle b)
        b)))

(defn- run-nativec! [bin input-file out-dir]
  (let [pb (ProcessBuilder. ^java.util.List
                            [(.getAbsolutePath ^java.io.File bin)
                             (.getAbsolutePath ^java.io.File input-file)
                             (.getAbsolutePath ^java.io.File out-dir)
                             (clang-path)])
        proc (.start pb)
        out-f (future (slurp (.getInputStream proc) :encoding "UTF-8"))
        err-f (future (slurp (.getErrorStream proc) :encoding "UTF-8"))
        rc (.waitFor proc)]
    {:exit rc :stdout @out-f :stderr @err-f}))

(deftest sh24-m8b-standalone-uniform-nativec-source-to-elf64
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m8b-nativec"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [bundle (get-nativec-bundle!)
            _ (is (= 17 (count (:archive-members bundle))))
            _ (is (empty? (:archive-duplicates bundle)))
            _ (is (empty? (:archive-unresolved bundle)))

            sample-src (str "(ns uniform.m8b-sample\n"
                            "  (:profile :meta)\n"
                            "  (:target :jvm)\n"
                            "  (:exports [sample-bundle])\n"
                            "  (:effects #{:memory/allocate})\n"
                            "  (:capabilities #{})\n"
                            "  (:safety :safe))\n\n"
                            "(defn sample-helper ^CompilerDatum [^CompilerDatum x]\n"
                            "  (native-first-datum [{:input x :sum (exact-integer-add 10 22) :prod (exact-integer-multiply 6 7) :flag true}]))\n\n"
                            "(defn sample-bundle ^CompilerDatum [^CompilerDatum x]\n"
                            "  (let [h (sample-helper x)\n"
                            "        v (native-map-datum h :input)\n"
                            "        s (native-map-datum h :sum)\n"
                            "        p (native-map-datum h :prod)]\n"
                            "    (native-first-datum [{:echo v :sum s :prod p :tag #{:m8b :ok}}])))\n")
            sample-file (io/file temp-dir "m8b_sample.uform")
            _ (spit sample-file sample-src :encoding "UTF-8")
            out-dir (io/file temp-dir "nativec-out")
            _ (.mkdirs out-dir)
            cli-res (run-nativec! (:nativec-bin bundle) sample-file out-dir)
            _ (is (= 0 (:exit cli-res)) cli-res)
            summary (edn/read-string (str/trim (:stdout cli-res)))
            _ (is (= :accepted (:status summary)) summary)
            _ (is (= 'uniform.m8b-sample (:namespace summary)))
            _ (is (= 0 (:clang-exit summary)))

            ll-file (io/file out-dir "emitted.ll")
            obj-file (io/file out-dir "emitted.o")
            _ (is (.isFile ll-file))
            _ (is (.isFile obj-file))
            hdr (probe/parse-elf64-header (Files/readAllBytes (.toPath obj-file)))
            _ (is (= :elf64 (:elf-class hdr)))
            _ (is (= :little (:elf-endianness hdr)))
            _ (is (= :x86_64 (:elf-machine hdr)))
            _ (is (= :relocatable (:elf-type hdr)))
            _ (is (pos? (:byte-count hdr)))

            ;; Stage2 JVM reference
            sp (.getCanonicalPath sample-file)
            emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! sp :jvm))
            jvm-plan (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter sp sample-src)
            jvm-val (bootstrap/p15-s23-stage2-runtime-execute-function
                     {:engine :sh24-m8b-jvm :compiler-artifact-plan? true}
                     jvm-plan 'sample-bundle [6])

            ;; Host-native execution of standalone uniform-nativec output
            fn-sym (get-in summary [:export-map 'sample-bundle])
            exec-res (probe/compile-and-run-host-native-llvm!
                      {:ir-modules [(:rt bundle) (str/split-lines (slurp ll-file :encoding "UTF-8"))]
                       :driver-ir-lines
                       ["declare ccc ptr @uniform_rt_datum_int(i64)"
                        "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"
                        (str "declare ccc ptr " fn-sym "(ptr)")
                        "define ccc i32 @main() {"
                        "entry:"
                        "  %a = call ccc ptr @uniform_rt_datum_int(i64 6)"
                        (str "  %r = call ccc ptr " fn-sym "(ptr %a)")
                        "  call ccc ptr @uniform_rt_datum_print_edn(ptr %r)"
                        "  ret i32 0"
                        "}"]
                       :work-dir (io/file temp-dir "run-emitted")
                       :binary-name "m8b-run-emitted"})]
        (is (= :host-native-execution-harness (:execution-harness exec-res)))
        (is (false? (:linux-release-evidence? exec-res)))
        (is (= 0 (:exit exec-res)) (:stderr exec-res))
        (is (= jvm-val (edn/read-string (str/trim (:stdout exec-res))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))

(deftest sh24-m8b-standalone-uniform-nativec-fail-closed-rejections
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh24-m8b-neg"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [bundle (get-nativec-bundle!)]
        (doseq [[label bad-src]
                [["malformed-syntax" "(ns bad.m8b)\n(defn f [x] (+ x 1"]
                 ["unresolved-symbol" "(ns bad.m8b (:profile :meta) (:target :jvm) (:exports [f]) (:effects #{}) (:capabilities #{}) (:safety :safe))\n(defn f [x] (+ x missing-var))"]
                 ["type-or-shape-invalid" "(ns bad.m8b (:profile :meta) (:target :jvm) (:exports [f]) (:effects #{}) (:capabilities #{}) (:safety :safe))\n(defn f ^UnknownType [x] x)"]
                 ["malformed-defn" "(ns bad.m8b (:profile :meta) (:target :jvm) (:exports [f]) (:effects #{}) (:capabilities #{}) (:safety :safe))\n(defn f 123)"]]]
          (let [bf (io/file temp-dir (str label ".uform"))
                od (io/file temp-dir (str "out-" label))
                _ (spit bf bad-src :encoding "UTF-8")
                _ (.mkdirs od)
                res (run-nativec! (:nativec-bin bundle) bf od)
                diag (try (edn/read-string (str/trim (:stdout res))) (catch Exception _ nil))]
            (is (not= 0 (:exit res)) {:label label :res res})
            (is (= :rejected (:status diag)) {:label label :res res})
            (is (not (.exists (io/file od "emitted.o"))) label))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))] (.delete f))))))
