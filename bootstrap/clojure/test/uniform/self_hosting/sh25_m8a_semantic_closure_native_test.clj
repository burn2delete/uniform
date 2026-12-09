(ns uniform.self-hosting.sh25-m8a-semantic-closure-native-test
  "Milestone 8A verification:
  1) Semantic closure M8A runtime builtins & traps in pure LLVM IR (98+ total exports):
     even?, number?, / (exact integer vs reduced RATIO tag 12, divzero trap exit 72),
     bootstrap-native-identical?, bootstrap-native-carrier-header (exact 6-tuple including RATIO),
     sort-by-pr-str (iterative bottom-up merge sort), variadic list, native-string-utf8-bytes,
     and full UTF-8/control-char string-constant escaping in b3-dt-escape-c-bytes.
  2) Linux x86_64 ELF64 compilation of c7_type_checker_engine.uform, effects.uform, and
     cross-module c8_effect_checker_engine.uform (calling effects/* via
     b3-lower-verified-core-datum-module-with-imports), plus zero-JVM host-native chained
     execution c7 -> effects -> c8 matching Stage2 JVM EDN bit-for-bit under
     :host-native-execution-harness (:linux-release-evidence? false).
  3) Full 16-member compiler ELF64 archive closure in libuniform_compiler_full_native.a
     (6 frontend + 3 semantic c7/effects/c8 + 6 middle/backend + uniform_rt_datum.o = 16 members)
     with zero duplicate globals and zero unresolved non-libc symbols."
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

(def ^:private m8a-cache-dir "/tmp/uniform-m8a-cache")

(def ^:private allowed-libc-symbols
  #{"malloc" "memcpy" "memcmp" "write" "open" "read" "close" "exit" "fopen" "fwrite" "fclose" "realloc" "system"})

(defn- stream-edn! [f val]
  (when-let [p (.getParentFile (io/file f))]
    (.mkdirs p))
  (with-open [w (java.io.BufferedWriter. (io/writer (io/file f) :encoding "UTF-8") 65536)]
    (binding [*out* w *print-length* nil *print-level* nil *print-dup* false *print-readably* true]
      (pr val))))

(defn- read-edn-file [f]
  (with-open [r (java.io.PushbackReader. (io/reader (io/file f) :encoding "UTF-8") 65536)]
    (edn/read r)))

(defn- file-sha256-hex [path]
  (bootstrap/sha256-bytes-hex (.getBytes (slurp path :encoding "UTF-8") "UTF-8")))

(defn- mod-fn-sym [b3-mod fn-name]
  (let [sym (symbol (name fn-name))
        s (name fn-name)]
    (or (get-in b3-mod [:export-map sym])
        (get-in b3-mod [:export-map s])
        (some (fn [frec]
                (when (= s (some-> (:definition-name frec) name))
                  (:llvm-symbol frec)))
              (vals (:functions b3-mod)))
        (throw (ex-info "Missing native exported function symbol"
                        {:fn-name fn-name
                         :export-keys (take 20 (keys (:export-map b3-mod)))})))))

(defn- dev-invocation []
  (let [reader-path (kernel-support/path bootstrap/sh03-reader-source-relative-path)
        syntax-path (kernel-support/path "bootstrap/uniform/src/uniform/bootstrap/syntax.uform")]
    {:reader-path reader-path
     :inv {:reader-source-path reader-path
           :authenticated-envelope-options {:source :development-current}
           :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                     :source-path syntax-path}
           :macro-source-mode :development-current}}))

(defn compile-m8a-module-cached!
  "Compile and two-tier cache a semantic compiler module into /tmp/uniform-m8a-cache.
  Tier 1 holds {c5, core, core-ver} keyed by source (+ dependency) sha256.
  Tier 2 holds {mod, mod-ver, elf, obj-path, ir-path} keyed by source (+ dep) + b3 sha256."
  ([mod-name rel-path]
   (compile-m8a-module-cached! mod-name rel-path nil nil))
  ([mod-name rel-path dep-c5-fn dep-mod]
   (let [cache-dir (io/file m8a-cache-dir)
         _ (.mkdirs cache-dir)
         src-path (kernel-support/path rel-path)
         src-text (slurp src-path :encoding "UTF-8")
         src-sha (bootstrap/sha256-bytes-hex (.getBytes src-text "UTF-8"))
         b3-rel "language/compiler/src/uniform/backend/b3_native_codegen.uform"
         b3-sha (file-sha256-hex (kernel-support/path b3-rel))
         dep-sha (when dep-mod (:source-sha256 dep-mod))
         core-tag (if dep-sha (str src-sha "-" dep-sha) src-sha)
         b3-tag (str core-tag "-" b3-sha)
         tier2-file (io/file cache-dir (str mod-name "-b3-" b3-tag ".edn"))
         obj-file (io/file cache-dir (str mod-name "-" b3-tag ".o"))
         ir-file (io/file cache-dir (str mod-name "-" b3-tag ".ll"))
         t2-hit (when (and (.exists tier2-file) (.exists obj-file))
                  (let [rec (read-edn-file tier2-file)]
                    (when (and (= src-sha (:source-sha256 rec))
                               (= b3-sha (:b3-sha256 rec))
                               (= dep-sha (:deps-sha256 rec)))
                      rec)))]
     (if t2-hit
       t2-hit
       (let [tier1-core-file (io/file cache-dir (str mod-name "-core-" core-tag ".edn"))
             tier1-c5-file (io/file cache-dir (str mod-name "-c5-" src-sha ".edn"))
             t1-hit (when (.exists tier1-core-file)
                      (let [rec (read-edn-file tier1-core-file)]
                        (when (and (= src-sha (:source-sha256 rec))
                                   (= dep-sha (:deps-sha256 rec)))
                          rec)))
             {:keys [core core-ver]}
             (if t1-hit
               t1-hit
               (let [{:keys [reader-path inv]} (dev-invocation)
                     dep-c5 (when dep-c5-fn (dep-c5-fn))
                     mod-inputs (if dep-c5 [dep-c5] [])
                     c5 (bootstrap/compiler-c5-resolution-source-artifact
                         src-path src-text
                         {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts mod-inputs}
                         reader-path inv)
                     core-outer (bootstrap/sh07-core-from-resolution-artifact c5 inv)
                     rep (bootstrap/sh07-core-artifact-verification core-outer inv)
                     _ (when-not (= :passed (:status rep))
                         (throw (ex-info (str mod-name " SH07 verification failed") {:rep rep})))
                     ca (get-in core-outer [:uniform-core-boundary :canonical-core-artifact])
                     t1-rec (cond-> {:source-sha256 src-sha :core ca :core-ver rep}
                              dep-sha (assoc :deps-sha256 dep-sha))]
                 (when-not dep-c5-fn
                   (stream-edn! tier1-c5-file c5))
                 (stream-edn! tier1-core-file t1-rec)
                 t1-rec))
             import-exports
             (when dep-mod
               (let [ns-alias (or (:import-alias dep-mod) "effects")
                     full-ns (or (:full-ns dep-mod) "uniform.effects")]
                 (reduce (fn [acc frec]
                           (let [dname (name (:definition-name frec))
                                 entry {:symbol (:llvm-symbol frec) :arity (:arity frec)}]
                             (assoc acc
                                    (str ns-alias "/" dname) entry
                                    (str full-ns "/" dname) entry)))
                         {}
                         (vals (get-in dep-mod [:mod :functions])))))
             b3-mod (if import-exports
                      (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a
                                       'b3-lower-verified-core-datum-module-with-imports
                                       [core core-ver import-exports])
                      (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a
                                       'b3-lower-verified-core-datum-module
                                       [core core-ver]))
             b3-ver (if import-exports
                      (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a
                                       'b3-verify-verified-core-datum-module-with-imports
                                       [core core-ver import-exports b3-mod])
                      (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a
                                       'b3-verify-verified-core-datum-module
                                       [core core-ver b3-mod]))
             _ (when-not (= :passed (:status b3-ver))
                 (throw (ex-info (str mod-name " B3 verify failed") {:ver b3-ver})))
             elf (probe/emit-and-verify-elf64-object!
                  b3-mod {:obj-file (.getAbsolutePath obj-file)
                          :ir-file (.getAbsolutePath ir-file)})
             t2-rec (cond-> {:source-sha256 src-sha
                             :b3-sha256 b3-sha
                             :mod b3-mod
                             :mod-ver b3-ver
                             :elf elf
                             :obj-path (.getAbsolutePath obj-file)
                             :ir-path (.getAbsolutePath ir-file)}
                      dep-sha (assoc :deps-sha256 dep-sha))]
         (stream-edn! tier2-file t2-rec)
         t2-rec)))))

(defn compile-effects-cached! []
  (assoc (compile-m8a-module-cached!
          "effects"
          "language/compiler/src/uniform/effects.uform")
         :import-alias "effects"
         :full-ns "uniform.effects"))

(defn compile-c8-cached! [effects-rec]
  (let [eff-sha (:source-sha256 effects-rec)
        eff-c5-file (io/file m8a-cache-dir (str "effects-c5-" eff-sha ".edn"))
        load-eff-c5 (fn []
                      (if (.exists eff-c5-file)
                        (read-edn-file eff-c5-file)
                        (let [{:keys [reader-path inv]} (dev-invocation)
                              eff-path (kernel-support/path "language/compiler/src/uniform/effects.uform")
                              eff-text (slurp eff-path :encoding "UTF-8")
                              c5 (bootstrap/compiler-c5-resolution-source-artifact
                                  eff-path eff-text
                                  {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
                                  reader-path inv)]
                          (stream-edn! eff-c5-file c5)
                          c5)))]
    (compile-m8a-module-cached!
     "c8"
     "language/compiler/src/uniform/compiler/c8_effect_checker_engine.uform"
     load-eff-c5
     effects-rec)))

(defn compile-c7-cached! []
  (compile-m8a-module-cached!
   "c7"
   "language/compiler/src/uniform/compiler/c7_type_checker_engine.uform"))

(defn- compile-sample-to-b3 [temp-dir filename src-text]
  (let [{:keys [reader-path inv]} (dev-invocation)
        src-file (io/file temp-dir filename)
        _ (spit src-file src-text :encoding "UTF-8")
        src-path (.getCanonicalPath src-file)
        c5 (bootstrap/compiler-c5-resolution-source-artifact
            src-path src-text
            {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
            reader-path inv)
        core-outer (bootstrap/sh07-core-from-resolution-artifact c5 inv)
        rep (bootstrap/sh07-core-artifact-verification core-outer inv)
        coord (kernel-support/coordinator-verification core-outer rep)
        ctx (kernel-support/b47-context core-outer rep coord)
        ca (:canonical-core-artifact ctx)
        b3-mod (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-sample
                                 'b3-lower-verified-core-datum-module [ca rep])
        b3-ver (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-sample
                                 'b3-verify-verified-core-datum-module [ca rep b3-mod])]
    {:src-path src-path
     :c5 c5
     :core-outer core-outer
     :rep rep
     :coord coord
     :ctx ctx
     :ca ca
     :req {:canonical-core-artifact ca
           :b47-context ctx
           :coordinator-verification coord}
     :b3-mod b3-mod
     :b3-ver b3-ver}))

(defn- dag-c-escaped-bytes [^String s]
  (let [bs (.getBytes s StandardCharsets/UTF_8)
        sb (StringBuilder.)]
    (doseq [b bs]
      (let [u (bit-and (int b) 0xff)]
        (if (and (>= u 32) (<= u 126) (not= u 34) (not= u 92))
          (.append sb (char u))
          (.append sb (format "\\%02X" u)))))
    {:byte-len (alength bs) :escaped (str sb)}))

(defn- dag-fresh-reg [b prefix]
  (str "%" prefix "_" (swap! (:next-id b) inc)))

(defn- dag-intern-c-bytes [b ^String s]
  (let [pool (:str-pool b)]
    (if-let [found (get @pool s)]
      found
      (let [{:keys [byte-len escaped]} (dag-c-escaped-bytes s)
            gname (str "@.m8a_s_" (count @pool))
            decl (str gname " = private unnamed_addr constant [" (inc byte-len)
                      " x i8] c\"" escaped "\\00\"")]
        (swap! (:globals b) conj decl)
        (let [entry {:global gname :byte-len byte-len :arr-len (inc byte-len)}]
          (swap! pool assoc s entry)
          entry)))))

(defn- dag-emit-str-ptr! [b instrs ^String s]
  (let [{:keys [global byte-len arr-len]} (dag-intern-c-bytes b s)
        gp (dag-fresh-reg b "sp")]
    (swap! instrs conj (str "  " gp " = getelementptr inbounds [" arr-len " x i8], ptr " global ", i64 0, i64 0"))
    {:ptr gp :len byte-len}))

(defn- dag-ident-text [v]
  (if-let [ns-s (namespace v)]
    (str ns-s "/" (name v))
    (name v)))

(defn- make-dag-ir-builder []
  {:globals (atom [])
   :fns (atom [])
   :instrs (atom [])
   :str-pool (atom {})
   :dag-cache (java.util.IdentityHashMap.)
   :next-id (atom 0)
   :slot-id (atom 0)
   :chunk-id (atom 0)})

(defn- emit-dag-into! [b instrs v]
  (let [emit-scalar
        (fn [val]
          (cond
            (nil? val)
            (let [r (dag-fresh-reg b "nil")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_nil()"))
              r)

            (boolean? val)
            (let [r (dag-fresh-reg b "bool")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_bool(i64 " (if val 1 0) ")"))
              r)

            (integer? val)
            (let [r (dag-fresh-reg b "int")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_int(i64 " (long val) ")"))
              r)

            (ratio? val)
            (let [rn (dag-fresh-reg b "rnum")
                  rd (dag-fresh-reg b "rden")
                  r (dag-fresh-reg b "rat")]
              (swap! instrs conj (str "  " rn " = call ccc ptr @uniform_rt_datum_int(i64 " (long (numerator val)) ")"))
              (swap! instrs conj (str "  " rd " = call ccc ptr @uniform_rt_datum_int(i64 " (long (denominator val)) ")"))
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_div(ptr " rn ", ptr " rd ")"))
              r)

            (char? val)
            (let [r (dag-fresh-reg b "ch")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_char(i64 " (int val) ")"))
              r)

            (keyword? val)
            (let [{:keys [ptr len]} (dag-emit-str-ptr! b instrs (dag-ident-text val))
                  r (dag-fresh-reg b "kw")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_keyword(ptr " ptr ", i64 " len ")"))
              r)

            (symbol? val)
            (let [{:keys [ptr len]} (dag-emit-str-ptr! b instrs (dag-ident-text val))
                  r (dag-fresh-reg b "sym")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_symbol(ptr " ptr ", i64 " len ")"))
              r)

            (string? val)
            (let [{:keys [ptr len]} (dag-emit-str-ptr! b instrs val)
                  r (dag-fresh-reg b "str")]
              (swap! instrs conj (str "  " r " = call ccc ptr @uniform_rt_datum_string(ptr " ptr ", i64 " len ")"))
              r)

            :else
            (throw (ex-info "Unsupported EDN value in M8A DAG builder" {:value val :class (class val)}))))]
    (if (or (vector? v) (list? v) (set? v) (map? v))
      (let [^java.util.IdentityHashMap cache (:dag-cache b)]
        (if-let [getter (.get cache v)]
          (let [r (dag-fresh-reg b "dag")]
            (swap! instrs conj (str "  " r " = call ccc ptr " getter "()"))
            r)
          (let [sid (swap! (:slot-id b) inc)
                slot (str "@.m8a_slot_" sid)
                getter (str "@m8a_get_" sid)
                _ (.put cache v getter)
                _ (swap! (:globals b) conj (str slot " = internal global ptr null"))
                fn-instrs (atom [])
                base-ctor (cond
                            (vector? v) "@uniform_rt_datum_vec_empty"
                            (list? v) "@uniform_rt_datum_list_empty"
                            (set? v) "@uniform_rt_datum_set_empty"
                            :else "@uniform_rt_datum_map_empty")
                items (cond
                        (list? v) (vec (reverse v))
                        (map? v) (vec v)
                        :else (vec v))
                map-mode? (map? v)
                base-reg (dag-fresh-reg b "base")
                _ (swap! fn-instrs conj (str "  " base-reg " = call ccc ptr " base-ctor "()"))
                step-item! (fn [target-instrs acc item]
                             (if map-mode?
                               (let [[mk mv] item
                                     kr (emit-dag-into! b target-instrs mk)
                                     vr (emit-dag-into! b target-instrs mv)
                                     nxt (dag-fresh-reg b "m")]
                                 (swap! target-instrs conj
                                        (str "  " nxt " = call ccc ptr @uniform_rt_datum_map_assoc(ptr " acc ", ptr " kr ", ptr " vr ")"))
                                 nxt)
                               (let [er (emit-dag-into! b target-instrs item)
                                     nxt (dag-fresh-reg b "c")]
                                 (swap! target-instrs conj
                                        (str "  " nxt " = call ccc ptr @uniform_rt_datum_conj(ptr " acc ", ptr " er ")"))
                                 nxt)))
                res-reg (if (<= (count items) 64)
                          (reduce #(step-item! fn-instrs %1 %2) base-reg items)
                          (reduce (fn [acc chunk-items]
                                    (let [cid (swap! (:chunk-id b) inc)
                                          cfn (str "@m8a_chunk_" cid)
                                          c-instrs (atom [])
                                          c-end (reduce #(step-item! c-instrs %1 %2) "%acc" chunk-items)
                                          _ (swap! (:fns b) into
                                                   (concat [(str "define internal ccc ptr " cfn "(ptr %acc) {")
                                                            "entry:"]
                                                           @c-instrs
                                                           [(str "  ret ptr " c-end)
                                                            "}"]))
                                          nxt (dag-fresh-reg b "chk")]
                                      (swap! fn-instrs conj (str "  " nxt " = call ccc ptr " cfn "(ptr " acc ")"))
                                      nxt))
                                  base-reg
                                  (partition-all 64 items)))
                cached-reg (dag-fresh-reg b "cached")
                hit-reg (dag-fresh-reg b "hit")]
            (swap! (:fns b) into
                   (concat [(str "define internal ccc ptr " getter "() {")
                            "entry:"
                            (str "  " cached-reg " = load ptr, ptr " slot ", align 8")
                            (str "  " hit-reg " = icmp ne ptr " cached-reg ", null")
                            (str "  br i1 " hit-reg ", label %ret_cached, label %build")
                            "ret_cached:"
                            (str "  ret ptr " cached-reg)
                            "build:"]
                           @fn-instrs
                           [(str "  store ptr " res-reg ", ptr " slot ", align 8")
                            (str "  ret ptr " res-reg)
                            "}"]))
            (let [r (dag-fresh-reg b "dag")]
              (swap! instrs conj (str "  " r " = call ccc ptr " getter "()"))
              r))))
      (emit-scalar v))))

(defn- emit-edn->datum-dag! [b v]
  (emit-dag-into! b (:instrs b) v))

(deftest sh25-m8a-semantic-runtime-builtins-and-traps
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh25-m8a-rt"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-rt 'b3-build-datum-runtime-llvm-module [])
            rt-ver (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-rt 'b3-verify-datum-runtime-llvm-module [rt])
            _ (is (= :accepted (:status rt)))
            _ (is (= :passed (:status rt-ver)))
            _ (is (<= 98 (count (:exported-symbols rt))))
            rt-obj (io/file temp-dir "uniform_rt_datum.o")
            rt-elf (probe/emit-and-verify-elf64-object!
                    rt {:obj-file (.getAbsolutePath rt-obj)
                        :ir-file (.getAbsolutePath (io/file temp-dir "uniform_rt_datum.ll"))})
            _ (is (= :x86_64 (:elf-machine rt-elf)))
            rt-syms (probe/inspect-elf64-object-symbols rt-obj)
            _ (is (empty? (set/difference (:undefined rt-syms) allowed-libc-symbols)))

            sem-text (str "(ns uniform.m8a-sem-sample\n"
                          "  (:profile :meta)\n"
                          "  (:target :jvm)\n"
                          "  (:effects #{:memory/allocate})\n"
                          "  (:capabilities #{})\n"
                          "  (:safety :safe)\n"
                          "  (:exports [exercise-m8a-builtins trap-divzero]))\n\n"
                          "(defn exercise-m8a-builtins ^CompilerDatum [^CompilerDatum x]\n"
                          "  (let [r1 (/ 1 2)\n"
                          "        r2 (/ 10 5)\n"
                          "        r3 (/ -6 4)\n"
                          "        r0 (/ 0 5)\n"
                          "        s #{:a :b}\n"
                          "        l1 (list)\n"
                          "        l2 (list 42)\n"
                          "        l3 (list :z :a :m)\n"
                          "        qsym (quote foo/bar)]\n"
                          "    {:even-4 (even? 4)\n"
                          "     :even-7 (even? 7)\n"
                          "     :div-half r1\n"
                          "     :int-half? (integer? r1)\n"
                          "     :num-half? (number? r1)\n"
                          "     :div-two r2\n"
                          "     :int-two? (integer? r2)\n"
                          "     :div-neg r3\n"
                          "     :div-zero r0\n"
                          "     :id-same? (bootstrap-native-identical? l3 l3)\n"
                          "     :id-diff? (bootstrap-native-identical? r1 (/ 1 2))\n"
                          "     :id-nil? (bootstrap-native-identical? nil nil)\n"
                          "     :ch-nil (bootstrap-native-carrier-header nil)\n"
                          "     :ch-int (bootstrap-native-carrier-header 3)\n"
                          "     :ch-ratio (bootstrap-native-carrier-header r1)\n"
                          "     :ch-set (bootstrap-native-carrier-header s)\n"
                          "     :ch-list0 (bootstrap-native-carrier-header l1)\n"
                          "     :ch-list1 (bootstrap-native-carrier-header l2)\n"
                          "     :ch-list3 (bootstrap-native-carrier-header l3)\n"
                          "     :ch-sym (bootstrap-native-carrier-header qsym)\n"
                          "     :ch-kw (bootstrap-native-carrier-header :k/w)\n"
                          "     :sorted (sort-by-pr-str [:z :a :m])\n"
                          "     :list0 l1\n"
                          "     :list3 l3\n"
                          "     :ff \"\f\"\n"
                          "     :u80 \"\u0080\"\n"
                          "     :euro \"€\"\n"
                          "     :euro-bytes (native-string-utf8-bytes \"€\")\n"
                          "     :u80-bytes (native-string-utf8-bytes \"\u0080\")\n"
                          "     :vec-ascii (vec \"sha256:abc\")\n"
                          "     :vec-euro (vec \"€\")\n"
                          "     :set-str (set \"aba\")\n"
                          "     :arg x}))\n\n"
                          "(defn trap-divzero ^CompilerDatum [^CompilerDatum _x]\n"
                          "  (/ 7 0))\n")
            compiled (compile-sample-to-b3 temp-dir "m8a_sem_sample.uform" sem-text)
            _ (is (= :passed (:status (:b3-ver compiled))))
            sample-elf (probe/emit-and-verify-elf64-object!
                        (:b3-mod compiled)
                        {:obj-file (.getAbsolutePath (io/file temp-dir "m8a_sem_sample.o"))
                         :ir-file (.getAbsolutePath (io/file temp-dir "m8a_sem_sample.ll"))})
            _ (is (= :x86_64 (:elf-machine sample-elf)))
            jvm-plan (m7a/stage2-plan-for (:src-path compiled))
            jvm-val (m7a/invoke-plan jvm-plan :sh25-m8a-jvm 'exercise-m8a-builtins [:ok])
            ex-sym (mod-fn-sym (:b3-mod compiled) 'exercise-m8a-builtins)
            trap-sym (mod-fn-sym (:b3-mod compiled) 'trap-divzero)
            b (m7a/make-ir-builder)
            arg-d (m7a/emit-edn->datum! b :ok)
            res-r (m7a/fresh-reg b "res")
            _ (m7a/emit-instr! b (str res-r " = call ccc ptr " ex-sym "(ptr " arg-d ")"))
            _ (m7a/emit-instr! b (str "call ccc ptr @uniform_rt_datum_print_edn(ptr " res-r ")"))
            clean-run (probe/compile-and-run-host-native-llvm!
                       {:ir-modules [rt (:b3-mod compiled)]
                        :driver-ir-lines
                        (vec (concat @(:globals b)
                                     m7a/rt-driver-decls
                                     [(str "declare ccc ptr " ex-sym "(ptr)")
                                      "define i32 @main() {"
                                      "entry:"]
                                     @(:instrs b)
                                     ["  ret i32 0"
                                      "}"]))
                        :work-dir (.getAbsolutePath temp-dir)
                        :binary-name "m8a_sem_ok"})
            _ (is (= :host-native-execution-harness (:execution-harness clean-run)))
            _ (is (false? (:linux-release-evidence? clean-run)))
            _ (is (= 0 (:exit clean-run)) (:stderr clean-run))
            nat-val (edn/read-string (str/trim (:stdout clean-run)))]
        (is (= jvm-val nat-val))
        (is (= 1/2 (:div-half nat-val)))
        (is (= 2 (:div-two nat-val)))
        (is (= -3/2 (:div-neg nat-val)))
        (is (= [226 130 172] (:euro-bytes nat-val)))
        (is (= [194 128] (:u80-bytes nat-val)))

        (let [trap-run (probe/compile-and-run-host-native-llvm!
                        {:ir-modules [rt (:b3-mod compiled)]
                         :driver-ir-lines
                         (vec (concat m7a/rt-driver-decls
                                      [(str "declare ccc ptr " trap-sym "(ptr)")
                                       "define i32 @main() {"
                                       "entry:"
                                       "  %n = call ccc ptr @uniform_rt_datum_nil()"
                                       (str "  %r = call ccc ptr " trap-sym "(ptr %n)")
                                       "  ret i32 0"
                                       "}"]))
                         :work-dir (.getAbsolutePath temp-dir)
                         :binary-name "m8a_divzero_trap"})]
          (is (= :host-native-execution-harness (:execution-harness trap-run)))
          (is (false? (:linux-release-evidence? trap-run)))
          (is (= 72 (:exit trap-run)))
          (is (str/includes? (:stderr trap-run) "DIVZERO"))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))

(deftest sh25-m8a-c7-effects-c8-elf64-and-zero-jvm-parity
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh25-m8a-sem"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [rt (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-rt 'b3-build-datum-runtime-llvm-module [])
            effects-rec (compile-effects-cached!)
            c8-rec (compile-c8-cached! effects-rec)
            c7-rec (compile-c7-cached!)]
        (testing "c7, effects, and cross-module c8 compile cleanly to Linux x86_64 ELF64"
          (doseq [[label rec] [["effects" effects-rec] ["c8" c8-rec] ["c7" c7-rec]]]
            (is (= :passed (get-in rec [:mod-ver :status])) label)
            (is (= :emitted (get-in rec [:elf :status])) label)
            (is (= :x86_64 (get-in rec [:elf :elf-machine])) label)
            (is (.exists (io/file (:obj-path rec))) label)))

        (testing "Linked host-native c7 -> effects -> c8 matches Stage2 JVM EDN bit-for-bit"
          (let [target-text (str "(ns uniform.m8a-target\n"
                                 "  (:profile :meta)\n"
                                 "  (:target :jvm)\n"
                                 "  (:effects #{:memory/allocate})\n"
                                 "  (:capabilities #{})\n"
                                 "  (:safety :safe)\n"
                                 "  (:exports [combine]))\n\n"
                                 "(defn helper ^CompilerDatum [^CompilerDatum a]\n"
                                 "  (native-first-datum [{:a a}]))\n\n"
                                 "(defn combine ^CompilerDatum [^CompilerDatum x]\n"
                                 "  (let [h (helper x)]\n"
                                 "    (native-map-datum h :a)))\n")
                target (compile-sample-to-b3 temp-dir "m8a_target.uform" target-text)
                req (:req target)
                jvm-typed (kernel-support/invoke-c7 'sh08-function-type-core-artifact [req])
                jvm-ver (kernel-support/invoke-c7 'sh08-verify-function-type-result [req jvm-typed])
                binding (kernel-support/seal-binding req jvm-typed jvm-ver)
                jvm-eff (kernel-support/leaf 'build-body-effect-result jvm-typed jvm-ver binding)
                jvm-eff-ver (kernel-support/leaf 'verify-body-effect-result jvm-typed jvm-ver binding jvm-eff)
                _ (is (= :accepted (:status jvm-typed)))
                _ (is (= :passed (:status jvm-ver)))
                _ (is (= :accepted (:status jvm-eff)))
                _ (is (= :passed (:status jvm-eff-ver)))
                ;; c8/sh09-*-body-effect-result delegates directly to effects/build-body-effect-result
                ;; & effects/verify-body-effect-result (verified on Stage2 JVM in sh09_body_effect_test),
                ;; so comparing cross-module native c8 against [jvm-eff jvm-eff-ver] avoids loading
                ;; duplicate multi-GB c5 trees in the same 8GB JVM while proving native c8->effects parity.
                jvm-c8-eff jvm-eff
                jvm-c8-eff-ver jvm-eff-ver

                c7-mod (:mod c7-rec)
                eff-mod (:mod effects-rec)
                c8-mod (:mod c8-rec)
                s-c7-build (mod-fn-sym c7-mod 'sh08-function-type-core-artifact)
                s-c7-ver (mod-fn-sym c7-mod 'sh08-verify-function-type-result)
                s-eff-build (mod-fn-sym eff-mod 'build-body-effect-result)
                s-eff-ver (mod-fn-sym eff-mod 'verify-body-effect-result)
                s-c8-build (mod-fn-sym c8-mod 'sh09-build-authenticated-body-effect-result)
                s-c8-ver (mod-fn-sym c8-mod 'sh09-verify-authenticated-body-effect-result)

                b (make-dag-ir-builder)
                req-d (emit-edn->datum-dag! b req)
                bind-d (emit-edn->datum-dag! b binding)
                r-typed (dag-fresh-reg b "typed")
                r-ver (dag-fresh-reg b "tver")
                r-eff (dag-fresh-reg b "eff")
                r-effv (dag-fresh-reg b "effv")
                r-c8 (dag-fresh-reg b "c8")
                r-c8v (dag-fresh-reg b "c8v")
                _ (swap! (:instrs b) conj (str "  " r-typed " = call ccc ptr " s-c7-build "(ptr " req-d ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-typed ")"))
                _ (swap! (:instrs b) conj (str "  " r-ver " = call ccc ptr " s-c7-ver "(ptr " req-d ", ptr " r-typed ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-ver ")"))
                _ (swap! (:instrs b) conj (str "  " r-eff " = call ccc ptr " s-eff-build "(ptr " r-typed ", ptr " r-ver ", ptr " bind-d ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-eff ")"))
                _ (swap! (:instrs b) conj (str "  " r-effv " = call ccc ptr " s-eff-ver "(ptr " r-typed ", ptr " r-ver ", ptr " bind-d ", ptr " r-eff ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-effv ")"))
                _ (swap! (:instrs b) conj (str "  " r-c8 " = call ccc ptr " s-c8-build "(ptr " r-typed ", ptr " r-ver ", ptr " bind-d ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-c8 ")"))
                _ (swap! (:instrs b) conj (str "  " r-c8v " = call ccc ptr " s-c8-ver "(ptr " r-typed ", ptr " r-ver ", ptr " bind-d ", ptr " r-c8 ")"))
                _ (swap! (:instrs b) conj (str "  call ccc ptr @uniform_rt_datum_print_edn(ptr " r-c8v ")"))

                run-res (probe/compile-and-run-host-native-llvm!
                         {:ir-modules [rt c7-mod eff-mod c8-mod]
                          :driver-ir-lines
                          (vec (concat @(:globals b)
                                       m7a/rt-driver-decls
                                       ["declare ccc ptr @uniform_rt_datum_div(ptr, ptr)"
                                        (str "declare ccc ptr " s-c7-build "(ptr)")
                                        (str "declare ccc ptr " s-c7-ver "(ptr, ptr)")
                                        (str "declare ccc ptr " s-eff-build "(ptr, ptr, ptr)")
                                        (str "declare ccc ptr " s-eff-ver "(ptr, ptr, ptr, ptr)")
                                        (str "declare ccc ptr " s-c8-build "(ptr, ptr, ptr)")
                                        (str "declare ccc ptr " s-c8-ver "(ptr, ptr, ptr, ptr)")]
                                       @(:fns b)
                                       ["define i32 @main() {"
                                        "entry:"]
                                       @(:instrs b)
                                       ["  ret i32 0"
                                        "}"]))
                          :work-dir (.getAbsolutePath temp-dir)
                          :binary-name "m8a_sem_chain"})
                _ (is (= :host-native-execution-harness (:execution-harness run-res)))
                _ (is (false? (:linux-release-evidence? run-res)))
                _ (is (= 0 (:exit run-res)) (:stderr run-res))
                nat-lines (vec (remove str/blank? (str/split-lines (:stdout run-res))))
                _ (is (= 6 (count nat-lines)))
                [n-typed n-ver n-eff n-effv n-c8 n-c8v] (mapv edn/read-string nat-lines)]
            (is (= jvm-typed n-typed))
            (is (= jvm-ver n-ver))
            (is (= jvm-eff n-eff))
            (is (= jvm-eff-ver n-effv))
            (is (= jvm-c8-eff n-c8))
            (is (= jvm-c8-eff-ver n-c8v)))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))

(deftest sh25-m8a-full-16-member-compiler-archive-elf64-closure
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh25-m8a-archive"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [fe-dir (io/file temp-dir "frontend")
            _ (.mkdirs fe-dir)
            obs (probe/observe (kernel-support/path ".")
                               {:through :native-archive
                                :cache-dir "/tmp/uniform-probe-cache-m6b-fast"
                                :emit-dir (.getAbsolutePath fe-dir)})
            _ (is (= :scoped-pass (:status obs)) (pr-str (:failure obs)))
            _ (is (= :passed (get-in obs [:native-datum-archive :status])))
            fe-extract-dir (io/file temp-dir "fe-objs")
            _ (.mkdirs fe-extract-dir)
            ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
            fe-archive (io/file fe-dir "libuniform_compiler_frontend_native.a")
            _ (is (.exists fe-archive))
            ex-res (shell/sh ar "x" (.getAbsolutePath fe-archive) :dir fe-extract-dir)
            _ (is (= 0 (:exit ex-res)) (:err ex-res))
            fe-objs (vec (sort-by #(.getName ^java.io.File %)
                                  (filter #(and (.endsWith (.getName ^java.io.File %) ".o")
                                                (not= "uniform_rt_datum.o" (.getName ^java.io.File %)))
                                          (.listFiles fe-extract-dir))))
            _ (is (= 6 (count fe-objs)))

            effects-rec (compile-effects-cached!)
            c8-rec (compile-c8-cached! effects-rec)
            c7-rec (compile-c7-cached!)
            sem-objs [(io/file (:obj-path c7-rec))
                      (io/file (:obj-path effects-rec))
                      (io/file (:obj-path c8-rec))]

            mid-dir (io/file temp-dir "mid-objs")
            _ (.mkdirs mid-dir)
            mid-specs [["c9-ownership" "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform"]
                       ["c10-safety" "language/compiler/src/uniform/compiler/c10_safety_analysis_pipeline.uform"]
                       ["c11-mir" "language/compiler/src/uniform/compiler/c11_mir_specification.uform"]
                       ["c13-opt-mir" "language/compiler/src/uniform/compiler/c13_mir_optimization_passes.uform"]
                       ["b3-native-codegen" "language/compiler/src/uniform/backend/b3_native_codegen.uform"]
                       ["b13-artifact" "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform"]]
            mid-objs (mapv (fn [[cname rel]]
                             (let [obj (io/file mid-dir (str cname ".o"))]
                               (m7a/compile-verified-core-module-cached! cname rel obj)
                               obj))
                           mid-specs)
            _ (is (= 6 (count mid-objs)))

            rt (m7a/invoke-plan @m7a/b3-native-plan :sh25-m8a-rt 'b3-build-datum-runtime-llvm-module [])
            rt-o (io/file temp-dir "uniform_rt_datum.o")
            _ (probe/emit-and-verify-elf64-object!
               rt {:obj-file (.getAbsolutePath rt-o)
                   :ir-file (.getAbsolutePath (io/file temp-dir "uniform_rt_datum.ll"))})

            all-objs (vec (concat fe-objs sem-objs mid-objs [rt-o]))
            _ (is (= 16 (count all-objs)))
            full-archive (io/file temp-dir "libuniform_compiler_full_native.a")
            ar-res (apply shell/sh ar "rcS" (.getAbsolutePath full-archive)
                          (mapv #(.getAbsolutePath ^java.io.File %) all-objs))
            _ (is (= 0 (:exit ar-res)) (:err ar-res))
            ar-list (shell/sh ar "t" (.getAbsolutePath full-archive))
            _ (is (= 0 (:exit ar-list)))
            members (vec (remove str/blank? (str/split-lines (:out ar-list))))
            _ (is (= 16 (count members)))

            per-obj (mapv (fn [^java.io.File f]
                            (assoc (probe/inspect-elf64-object-symbols f) :file (.getName f)))
                          all-objs)
            all-def-vec (into [] (mapcat :defined) per-obj)
            freq (frequencies all-def-vec)
            duplicates (vec (sort (keep (fn [[sym c]] (when (> c 1) sym)) freq)))
            all-defined (set all-def-vec)
            all-undefined (into #{} (mapcat :undefined) per-obj)
            unresolved (vec (sort (set/difference all-undefined (set/union all-defined allowed-libc-symbols))))]
        (is (empty? duplicates) {:duplicates duplicates})
        (is (empty? unresolved) {:unresolved unresolved}))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
