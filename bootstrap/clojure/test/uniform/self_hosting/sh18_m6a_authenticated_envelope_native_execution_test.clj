(ns uniform.self-hosting.sh18-m6a-authenticated-envelope-native-execution-test
  "Milestone 6A verification: full real authenticated_envelope.uform (62 functions +
  1 module-level def) compiled through C5..C13 -> B3 native datum codegen -> Linux x86_64
  ELF64 object + ar rcS archive + nm closure + zero-JVM host native execution parity
  against Stage2 JVM across predicates, authenticated-envelope-build-template, and
  authenticated-envelope-verify-template (accepted and rejected paths)."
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

(def ^:private envelope-plan
  (delay (stage2-plan-for "language/compiler/src/uniform/compiler/authenticated_envelope.uform")))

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
        owned (invoke-plan @c9-plan :sh18-m6a-c9 'sh10-build-module-ownership-result [effected effect-ver])
        own-ver (invoke-plan @c9-plan :sh18-m6a-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
        safety (invoke-plan @c10-plan :sh18-m6a-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
        safety-ver (invoke-plan @c10-plan :sh18-m6a-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
        mir (invoke-plan @c11-plan :sh18-m6a-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
        mir-ver (invoke-plan @c11-plan :sh18-m6a-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
        opt (invoke-plan @c13-plan :sh18-m6a-c13 'sh16-optimize-module-mir-result [mir mir-ver])
        opt-ver (invoke-plan @c13-plan :sh18-m6a-c13 'sh16-verify-module-mir-result [mir mir-ver opt])]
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
  (let [n (swap! (:next-id b) inc)]
    (str "%" prefix "_" n)))

(defn- intern-c-bytes [b ^String s]
  (let [pool (:str-pool b)]
    (if-let [found (get @pool s)]
      found
      (let [{:keys [byte-len escaped]} (llvm-c-escaped-bytes s)
            gname (str "@.m6a_s_" (count @pool))
            decl (str gname " = private unnamed_addr constant [" (inc byte-len)
                      " x i8] c\"" escaped "\\00\"")]
        (swap! (:globals b) conj decl)
        (let [entry {:global gname :byte-len byte-len :arr-len (inc byte-len)}]
          (swap! pool assoc s entry)
          entry)))))

(defn- emit-instr! [b line]
  (swap! (:instrs b) conj (str "  " line)))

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
    (let [{:keys [global byte-len arr-len]} (intern-c-bytes b (named-ident-text v))
          gp (fresh-reg b "kp")
          r (fresh-reg b "kw")]
      (emit-instr! b (str gp " = getelementptr inbounds [" arr-len " x i8], ptr " global ", i64 0, i64 0"))
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_keyword(ptr " gp ", i64 " byte-len ")"))
      r)

    (symbol? v)
    (let [{:keys [global byte-len arr-len]} (intern-c-bytes b (named-ident-text v))
          gp (fresh-reg b "sp")
          r (fresh-reg b "sym")]
      (emit-instr! b (str gp " = getelementptr inbounds [" arr-len " x i8], ptr " global ", i64 0, i64 0"))
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_symbol(ptr " gp ", i64 " byte-len ")"))
      r)

    (string? v)
    (let [{:keys [global byte-len arr-len]} (intern-c-bytes b v)
          gp (fresh-reg b "stp")
          r (fresh-reg b "str")]
      (emit-instr! b (str gp " = getelementptr inbounds [" arr-len " x i8], ptr " global ", i64 0, i64 0"))
      (emit-instr! b (str r " = call ccc ptr @uniform_rt_datum_string(ptr " gp ", i64 " byte-len ")"))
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
    (throw (ex-info "Unsupported EDN value in M6A native driver builder" {:value v}))))

(defn- sample-descriptor []
  (let [fact-families [:type :effect :ownership :capability :safety
                       :runtime-checks :capability-proofs :proofs :source-map :effect-order]
        projection-names [:stage-record :reference-graph]
        identity-names [:fixture-source :fixture-plan]
        cid (fn [v] (bootstrap/p15-s23-c6c10-canonical-digest "<sh18-m6a-test>" v))
        iid (fn [dom pre] (cid {:domain dom :semantic-input pre}))
        src-hash (str "sha256:" (bootstrap/sha256-hex "(ns m6a.fixture)\n(defn main [] 7)\n"))
        plan-hash (cid {:plan :fixture})
        fns-hash (cid {:fns :fixture})
        bldr-hash (cid {:builder :main})
        ev-id (cid {:domain :uniform/sh02-evidence-v1 :source-content-hash src-hash :plan-semantic-hash plan-hash})
        stage-rec {:source-content-hash src-hash
                   :plan-semantic-hash plan-hash
                   :functions-semantic-hash fns-hash
                   :builder-semantic-hash bldr-hash}
        ref-graph {:root-id "module"
                   :node-ids ["module" "main" "return"]
                   :edges [{:from "module" :role :contains :to "main"}
                           {:from "main" :role :returns :to "return"}]}
        facts (mapv (fn [fam]
                      (let [val {:family fam :entries []}]
                        {:name fam
                         :disposition :preserved
                         :input val
                         :output val
                         :input-count (count val)
                         :output-count (count val)
                         :evidence-ids [ev-id]}))
                    fact-families)
        src-pre {:source-content-hash src-hash :source-byte-count 30}
        pln-pre {:source-content-hash src-hash :plan-semantic-hash plan-hash :functions-semantic-hash fns-hash}]
    {:artifact :uniform/private-authenticated-envelope-descriptor
     :schema-version 2
     :stage :sh02-fixture
     :artifact-kind :uniform/sh02-fixture-plan
     :source-revision {:owner :sh-envelope
                       :source-language :uniform
                       :logical-source-path "self-hosting/sh-02/envelope-comparison"
                       :source-content-hash src-hash
                       :source-byte-count 30
                       :plan-semantic-hash plan-hash
                       :functions-semantic-hash fns-hash
                       :builder-function 'main
                       :builder-semantic-hash bldr-hash
                       :function-shapes {'main {:arity 0 :params []}}}
     :projection-contract {:contract-kind :uniform/sh02-fixture-envelope-contract
                           :contract-version 1
                           :profile :hosted
                           :target :jvm
                           :required-semantic-projections projection-names
                           :required-fact-families fact-families
                           :required-identity-subjects identity-names}
     :semantic-projections [{:name :stage-record
                             :role :complete-stage-projection
                             :entry-count (count stage-rec)
                             :value stage-rec}
                            {:name :reference-graph
                             :role :explicit-reference-closure-source
                             :entry-count (count ref-graph)
                             :value ref-graph}]
     :fact-transitions facts
     :effect-capability-relation {:effect-facts {:declared #{} :observed #{}}
                                  :capability-facts {:required #{} :granted #{}}
                                  :capability-proof-facts {:proof-ids [ev-id]}
                                  :effect-order []
                                  :provider-selections []
                                  :grant-scopes []}
     :proof-composite {:proof-records [{:proof-id ev-id :status :checked}]
                       :proof-certificate-table {ev-id {:status :checked}}
                       :proof-summary {:required 1 :checked 1}
                       :proof-usage [{:proof-id ev-id :used-by :fixture-plan}]}
     :preservation {:requires fact-families
                    :preserves fact-families
                    :invalidates []
                    :regenerates []
                    :residual-checks [:identity-subject-equality
                                      :digest-graph-reachability]}
     :identity-subjects [{:name :fixture-source
                          :domain :uniform/sh02-fixture-source-v1
                          :preimage src-pre
                          :observed-id (iid :uniform/sh02-fixture-source-v1 src-pre)}
                         {:name :fixture-plan
                          :domain :uniform/sh02-fixture-plan-v1
                          :preimage pln-pre
                          :observed-id (iid :uniform/sh02-fixture-plan-v1 pln-pre)}]
     :lineage [{:stage :stage2-plan
                :artifact-kind :uniform/stage2-compiler-artifact-plan
                :semantic-id plan-hash
                :artifact-id (cid {:plan plan-hash})
                :verification-id ev-id
                :relation :produced-from-source}]
     :reference-closure {:root-id "module"
                         :node-ids ["module" "main" "return"]
                         :edges [{:from "module" :role :contains :to "main"}
                                 {:from "main" :role :returns :to "return"}]
                         :fact-reference-ids ["fact/type" "fact/effect"]
                         :origin-reference-ids ["origin/main"]
                         :proof-reference-ids [ev-id]
                         :runtime-check-reference-ids []
                         :observed-node-count 3
                         :observed-edge-count 2
                         :observed-maximum-depth 2}
     :actual-path-provenance {:source-path "/tmp/m6a-fixture/main.uform"
                              :workspace-root "/tmp/m6a-fixture"
                              :invocation-root "/tmp/m6a-fixture"}}))

(defn- build-m6a-parity-driver [exports cases]
  (let [b (make-ir-builder)
        fn-sym (fn [n] (get exports (symbol (name n))))
        decls (->> cases
                   (map (fn [{:keys [fn-name args]}]
                          (str "declare ccc ptr " (fn-sym fn-name) "("
                               (str/join ", " (repeat (count args) "ptr")) ")")))
                   distinct
                   vec)]
    (doseq [{:keys [fn-name args]} cases]
      (let [arg-regs (mapv #(emit-edn->datum! b %) args)
            out-reg (fresh-reg b "res")
            pr-reg (fresh-reg b "pr")
            call-args (str/join ", " (map #(str "ptr " %) arg-regs))]
        (emit-instr! b (str out-reg " = call ccc ptr " (fn-sym fn-name) "(" call-args ")"))
        (emit-instr! b (str pr-reg " = call ccc ptr @uniform_rt_datum_print_edn(ptr " out-reg ")"))))
    (vec
     (concat
      ["; M6A authenticated_envelope zero-JVM parity driver"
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
       "declare ccc ptr @uniform_rt_datum_print_edn(ptr)"]
      decls
      @(:globals b)
      ["define ccc i32 @main() {"
       "entry:"]
      @(:instrs b)
      ["  ret i32 0"
       "}"]))))

(deftest sh18-m6a-authenticated-envelope-native-elf64-and-zero-jvm-parity
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh18-m6a-ae"
                           (make-array java.nio.file.attribute.FileAttribute 0)))]
    (try
      (let [{:keys [core opt-mir opt-mir-ver]}
            (compile-file-through-opt-mir "language/compiler/src/uniform/compiler/authenticated_envelope.uform")
            rt (invoke-plan @b3-native-plan :sh18-m6a-rt 'b3-build-datum-runtime-llvm-module [])
            rt-ver (invoke-plan @b3-native-plan :sh18-m6a-rt 'b3-verify-datum-runtime-llvm-module [rt])
            ae-mod (invoke-plan @b3-native-plan :sh18-m6a-ae 'b3-lower-native-datum-module [core opt-mir opt-mir-ver])
            ae-ver (invoke-plan @b3-native-plan :sh18-m6a-ae 'b3-verify-native-datum-module [core opt-mir opt-mir-ver ae-mod])]
        (is (= :accepted (:status rt)))
        (is (= :passed (:status rt-ver)))
        (is (<= 67 (count (:exported-symbols rt))))
        (is (= :accepted (:status ae-mod)) (pr-str (:diagnostics ae-mod)))
        (is (= :passed (:status ae-ver)) (pr-str (:diagnostics ae-ver)))
        (is (= 63 (count (:functions ae-mod))))
        (is (= 1 (:def-count ae-mod)))

        (testing "Linux x86_64 ELF64 .o + POSIX ar rcS + /usr/bin/nm closure (0 dups, 0 unresolved)"
          (let [mod-o (io/file temp-dir "authenticated_envelope.o")
                rt-o (io/file temp-dir "uniform_rt_datum.o")
                mod-elf (probe/emit-and-verify-elf64-object! ae-mod {:obj-file mod-o})
                rt-elf (probe/emit-and-verify-elf64-object! rt {:obj-file rt-o})
                ar (if (.canExecute (io/file "/usr/bin/ar")) "/usr/bin/ar" "ar")
                ar-file (io/file temp-dir "libauthenticated_envelope_m6a.a")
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

        (testing "Zero-JVM host native execution matches Stage2 JVM for predicates, build-template, and verify-template"
          (let [valid-desc (sample-descriptor)
                bad-desc (assoc-in valid-desc [:source-revision :logical-source-path] "/abs/invalid.uform")
                built-jvm (invoke-plan @envelope-plan :sh18-m6a-jvm 'authenticated-envelope-build-template [valid-desc])
                tampered-template (assoc (:artifact-template built-jvm) :schema-version 99)
                valid-sha (str "sha256:" (apply str (repeat 64 "a")))
                cases [{:fn-name 'authenticated-envelope-contract :args []}
                       {:fn-name 'ae-exact-keys? :args [{:a 1 :b false} #{:a :b}]}
                       {:fn-name 'ae-exact-keys? :args [{:a 1 :extra 2} #{:a :b}]}
                       {:fn-name 'ae-sha256-id? :args [valid-sha]}
                       {:fn-name 'ae-sha256-id? :args ["sha256:bad"]}
                       {:fn-name 'ae-logical-source-path? :args ["self-hosting/sh-02/envelope-comparison"]}
                       {:fn-name 'ae-logical-source-path? :args ["../escape.uform"]}
                       {:fn-name 'ae-logical-reference-id? :args ["compiler/source:1"]}
                       {:fn-name 'ae-logical-reference-id? :args ["C:\\source.uform"]}
                       {:fn-name 'ae-conj-unique :args [[:a :b] :c]}
                       {:fn-name 'ae-conj-unique :args [[:a :b] :b]}
                       {:fn-name 'ae-all-unique? :args [[:a :b :c] []]}
                       {:fn-name 'ae-all-unique? :args [[:a :b :a] []]}
                       {:fn-name 'authenticated-envelope-build-template :args [valid-desc]}
                       {:fn-name 'authenticated-envelope-build-template :args [bad-desc]}
                       {:fn-name 'authenticated-envelope-verify-template
                        :args [valid-desc (:artifact-template built-jvm) (:digest-requests built-jvm)]}
                       {:fn-name 'authenticated-envelope-verify-template
                        :args [valid-desc tampered-template (:digest-requests built-jvm)]}]
                contract-expected
                (let [forms (edn/read-string
                             (str "[" (slurp (kernel-support/path "language/compiler/src/uniform/compiler/authenticated_envelope.uform")
                                             :encoding "UTF-8") "]"))]
                  (some (fn [form]
                          (when (and (seq? form)
                                     (= 'def (first form))
                                     (= 'authenticated-envelope-contract (second form)))
                            (nth form 2)))
                        forms))
                jvm-results (mapv (fn [{:keys [fn-name args]}]
                                    (if (= fn-name 'authenticated-envelope-contract)
                                      contract-expected
                                      (invoke-plan @envelope-plan :sh18-m6a-jvm fn-name args)))
                                  cases)
                driver-lines (build-m6a-parity-driver (:export-map ae-mod) cases)
                exec-res (probe/compile-and-run-host-native-llvm!
                          {:ir-modules [ae-mod rt]
                           :driver-ir-lines driver-lines
                           :work-dir (io/file temp-dir "m6a-ae-parity")
                           :binary-name "ae-m6a-parity"})
                native-lines (->> (str/split-lines (str/trimr (:stdout exec-res)))
                                  (remove str/blank?)
                                  vec)
                native-results (mapv edn/read-string native-lines)]
            (is (= :host-native-execution-harness (:execution-harness exec-res)))
            (is (false? (:linux-release-evidence? exec-res)))
            (is (zero? (:exit exec-res)) (:stderr exec-res))
            (is (= (count cases) (count native-results))
                (str "Native output line count mismatch; stderr=" (:stderr exec-res)))
            (doseq [[idx [{:keys [fn-name]} jvm-val nat-val]]
                    (map-indexed vector (map vector cases jvm-results native-results))]
              (is (= jvm-val nat-val)
                  (str "Parity mismatch at case " idx " (" fn-name ")")))
            (is (= :accepted (:status (nth native-results 13))))
            (is (= :rejected (:status (nth native-results 14))))
            (is (= :template-replay-passed (:status (nth native-results 15))))
            (is (= :rejected (:status (nth native-results 16))))))

        (testing "Negative codegen verification rejects tampered module (B3-PASS) and mismatched Core (B1-INPUT)"
          (let [tampered (invoke-plan @b3-native-plan :sh18-m6a-neg 'b3-verify-native-datum-module
                                      [core opt-mir opt-mir-ver
                                       (assoc ae-mod :declaration-lines ["; tampered"])])
                mismatched (invoke-plan @b3-native-plan :sh18-m6a-neg 'b3-verify-native-datum-module
                                        [(assoc core :artifact-id "sha256:0000000000000000000000000000000000000000000000000000000000000000")
                                         opt-mir opt-mir-ver ae-mod])]
            (is (= :rejected (:status tampered)))
            (is (= "B3-PASS" (get-in tampered [:diagnostics 0 :rule])))
            (is (= :rejected (:status mismatched)))
            (is (= "B1-INPUT" (get-in mismatched [:diagnostics 0 :rule]))))))
      (finally
        (doseq [f (reverse (file-seq temp-dir))]
          (.delete f))))))
