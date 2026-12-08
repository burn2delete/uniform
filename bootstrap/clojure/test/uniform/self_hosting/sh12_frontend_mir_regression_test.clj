(ns uniform.self-hosting.sh12-frontend-mir-regression-test
  "Regression tests for Milestone 2C SH-12 / C11 module-level target-independent
  MIR construction and verification over verified SH-09, SH-10, and SH-11 products."
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]))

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

(defn- invoke-c9 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh12-regression-c9 :compiler-artifact-plan? true}
   @c9-plan function arguments))

(defn- invoke-c10 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh12-regression-c10 :compiler-artifact-plan? true}
   @c10-plan function arguments))

(defn- invoke-c11 [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh12-regression-c11 :compiler-artifact-plan? true}
   @c11-plan function arguments))

(defn- current-c10-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (java.nio.file.Files/createTempDirectory
                           "sh12-frontend-regression"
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
            safety-ver (invoke-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])]
        {:effected effected
         :effect-verification effect-ver
         :owned owned
         :ownership-verification own-ver
         :safety safety
         :safety-verification safety-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private accepted-mir-source
  (str
   "(ns uniform.sh12-frontend-regression\n"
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

(def ^:private baseline-products
  (delay
    (current-c10-products "sh12-accepted.uform" accepted-mir-source)))

(defn- build-args []
  (let [{:keys [effected effect-verification owned ownership-verification safety safety-verification]}
        @baseline-products]
    [effected effect-verification owned ownership-verification safety safety-verification]))

(deftest sh12-module-mir-builds-and-verifies-cfg-guards-and-compact-tables
  (let [args (build-args)
        mir (invoke-c11 'sh12-build-module-mir-result args)
        ver (invoke-c11 'sh12-verify-module-mir-result (conj args mir))
        summary (:mir-summary mir)
        fn-id (first (:function-order mir))
        fn-mir (get (:functions mir) fn-id)
        blocks (:blocks fn-mir)
        block-vals (vals blocks)
        all-insts (mapcat :instructions block-vals)
        rt-ops (filter #(= :runtime-check (:opcode %)) all-insts)
        term-kinds (set (map #(get-in % [:terminator :kind]) block-vals))]
    (is (= :accepted (:status mir)) (pr-str (:diagnostics mir)))
    (is (= :uniform/sh12-authenticated-module-mir-template (:artifact mir)))
    (is (= :passed (:status ver)) (pr-str (:diagnostics ver)))
    (is (= :uniform/sh12-authenticated-module-mir-verification (:artifact ver)))
    (is (= 1 (:function-count summary)))
    (is (pos? (:conditional-branch-count summary)))
    (is (> (:block-count summary) 1))
    (is (pos? (:runtime-check-op-count summary)))
    (is (= (:runtime-check-op-count summary) (count rt-ops)))
    (is (= #{:conditional-branch :branch :return} term-kinds))
    ;; Every join block receives block arguments from branch terminators.
    (is (some #(and (= :conditional-branch (get-in % [:terminator :kind]))
                    (= 2 (count (get-in % [:terminator :successors]))))
              block-vals))
    (is (some #(and (seq (:arguments %))
                    (= :block-argument (:kind (first (:arguments %)))))
              block-vals))
    ;; Every :runtime-checked operation is guarded immediately by a :check-token.
    (doseq [inst all-insts
            :when (and (not= :runtime-check (:opcode inst))
                       (= :runtime-checked (get-in inst [:facts :safety-outcome])))]
      (is (= [:check-token (:core-node-id inst)] (first (:operands inst)))))
    ;; Compact tables omit heavyweight raw AST payloads while covering every node.
    (is (= (set (keys (:outcomes (nth args 4))))
           (set (keys (:effect-table mir)))
           (set (keys (:source-map mir)))))))

(deftest sh12-module-mir-enforces-all-ten-c11-diagnostic-rules
  (let [[effected effect-ver owned own-ver safety safety-ver :as args] (build-args)
        mir (invoke-c11 'sh12-build-module-mir-result args)
        fn-id (first (:function-order mir))
        fn-mir (get (:functions mir) fn-id)
        entry-id (:entry fn-mir)
        entry-blk (get (:blocks fn-mir) entry-id)
        inst0 (first (:instructions entry-blk))
        rt-inst (some #(when (= :runtime-check (:opcode %)) %)
                      (mapcat :instructions (vals (:blocks fn-mir))))
        rt-cid (:core-node-id rt-inst)
        eff-inst-idx (first (keep-indexed (fn [i inst]
                                            (when (seq (:effects inst)) i))
                                          (:instructions entry-blk)))
        verify-rule (fn [cand]
                      (-> (invoke-c11 'sh12-verify-module-mir-result (conj args cand))
                          :diagnostics
                          first
                          :rule))]
    (testing "C11-MODULE: untrusted upstream or malformed module shape"
      (let [bad-build (invoke-c11 'sh12-build-module-mir-result
                                  [(assoc effected :status :rejected) effect-ver owned own-ver safety safety-ver])]
        (is (= :rejected (:status bad-build)))
        (is (= "C11-MODULE" (get-in bad-build [:diagnostics 0 :rule]))))
      (is (= "C11-MODULE" (verify-rule (dissoc mir :functions)))))

    (testing "C11-TARGET-LEAK: target-specific opcode in generic MIR"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :opcode] :llvm-ir)]
        (is (= "C11-TARGET-LEAK" (verify-rule cand)))))

    (testing "C11-BLOCK: missing terminator or predecessor mismatch"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :terminator] nil)]
        (is (= "C11-BLOCK" (verify-rule cand)))))

    (testing "C11-DOMINANCE: operand use without dominating definition"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :operands]
                           [[:val "missing-ssa-def"]])]
        (is (= "C11-DOMINANCE" (verify-rule cand)))))

    (testing "C11-TYPE: instruction type mismatch against C7 type table"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :type]
                           :uniform.type/tampered)]
        (is (= "C11-TYPE" (verify-rule cand)))))

    (testing "C11-EFFECT: effectful instruction stripped of ordering constraint"
      (when eff-inst-idx
        (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions eff-inst-idx :ordering] nil)]
          (is (= "C11-EFFECT" (verify-rule cand)))))
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :effects] nil)]
        (is (= "C11-EFFECT" (verify-rule cand)))))

    (testing "C11-SAFETY: runtime-check erasure or missing safety outcome"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :facts :safety-outcome] nil)]
        (is (= "C11-SAFETY" (verify-rule cand))))
      (let [cand (update mir :runtime-check-table assoc rt-cid
                         (assoc (get (:runtime-check-table mir) rt-cid) :condition :erased))]
        (is (= "C11-SAFETY" (verify-rule cand)))))

    (testing "C11-ORIGIN: instruction missing source map provenance"
      (let [cand (assoc-in mir [:functions fn-id :blocks entry-id :instructions 0 :source] nil)]
        (is (= "C11-ORIGIN" (verify-rule cand)))))

    (testing "C11-DOMAIN: unanchored or malformed domain anchor"
      (let [cand (assoc mir :domain-anchors [{:domain :efir :anchor-id "a1"}])]
        (is (= "C11-DOMAIN" (verify-rule cand)))))

    (testing "C11-VERIFY: subtle metadata substitution caught by exact parity"
      (let [cand (assoc mir :module-id [:mir :tampered (:source-core mir)])]
        (is (= "C11-VERIFY" (verify-rule cand)))))))
