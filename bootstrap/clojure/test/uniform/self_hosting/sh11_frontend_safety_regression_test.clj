(ns uniform.self-hosting.sh11-frontend-safety-regression-test
  "Regression tests for Milestone 2B SH-11 / C10 module-level safety analysis
  over verified SH-09 and SH-10 products (D8 four-outcome partition)."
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

(defn- invoke-c9
  [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh11-regression-c9
    :compiler-artifact-plan? true}
   @c9-plan
   function
   arguments))

(defn- invoke-c10
  [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh11-regression-c10
    :compiler-artifact-plan? true}
   @c10-plan
   function
   arguments))

(defn- current-c8-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (java.nio.file.Files/createTempDirectory
                           "sh11-frontend-regression"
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
            own-ver (invoke-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])]
        {:effected effected
         :effect-verification effect-ver
         :owned owned
         :ownership-verification own-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private accepted-safety-source
  (str
   "(ns uniform.sh11-frontend-regression\n"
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
    (current-c8-products "sh11-accepted.uform" accepted-safety-source)))

(defn- rebind
  [ver updated]
  (assoc ver :expected updated :candidate updated))

(deftest sh11-module-safety-accepts-verified-frontend-module-with-d8-outcomes
  (let [{:keys [effected effect-verification owned ownership-verification]} @baseline-products
        _ (is (= :accepted (:status effected)) (pr-str (:diagnostics effected)))
        _ (is (= :passed (:status effect-verification)))
        _ (is (= :accepted (:status owned)) (pr-str (:diagnostics owned)))
        _ (is (= :passed (:status ownership-verification)))
        safety (invoke-c10 'sh11-build-module-safety-result
                           [effected effect-verification owned ownership-verification])
        safety-ver (invoke-c10 'sh11-verify-module-safety-result
                               [effected effect-verification owned ownership-verification safety])
        summary (:safety-summary safety)
        conditions (set (map :condition (:runtime-checks safety)))]
    (is (= :accepted (:status safety)) (pr-str (:diagnostics safety)))
    (is (= :uniform/sh11-authenticated-module-safety-core-template (:artifact safety)))
    (is (= :passed (:status safety-ver)))
    (is (= (:total-operations summary)
           (+ (:proven-safe-count summary)
              (:runtime-checked-count summary)
              (:rejected-count summary)
              (:unsafe-island-count summary))))
    (is (pos? (:proven-safe-count summary)))
    (is (pos? (:runtime-checked-count summary)))
    (is (= (:runtime-check-count summary) (count (:runtime-checks safety))))
    (is (contains? conditions :bounds))
    (is (contains? conditions :nonzero-divisor))
    (is (contains? conditions :checked-carrier-shape))
    (is (= (set (keys (get-in effected [:effect-graph :nodes])))
           (set (keys (:outcomes safety)))))
    (is (every? #(contains? #{:proven-safe :runtime-checked :rejected :unsafe-island}
                            (:outcome %))
                (vals (:outcomes safety))))))

(deftest sh11-module-safety-enforces-d8-and-rejects-tamper-or-policy-gaps
  (let [{:keys [effected effect-verification owned ownership-verification]} @baseline-products
        safety (invoke-c10 'sh11-build-module-safety-result
                           [effected effect-verification owned ownership-verification])
        sample-node-id (first (keys (get-in effected [:effect-graph :nodes])))]
    (testing "tampered upstream verification or mismatched node count fails C10-NO-OUTCOME"
      (let [bad-eff-ver (invoke-c10 'sh11-build-module-safety-result
                                    [effected (assoc effect-verification :status :rejected)
                                     owned ownership-verification])
            bad-own-ver (invoke-c10 'sh11-build-module-safety-result
                                    [effected effect-verification
                                     owned (assoc ownership-verification :status :rejected)])
            mismatch-own (assoc-in owned [:effect-graph-summary :node-count] 0)
            bad-join (invoke-c10 'sh11-build-module-safety-result
                                 [effected effect-verification
                                  mismatch-own (rebind ownership-verification mismatch-own)])]
        (is (= :rejected (:status bad-eff-ver)))
        (is (= "C10-NO-OUTCOME" (get-in bad-eff-ver [:diagnostics 0 :rule])))
        (is (= :rejected (:status bad-own-ver)))
        (is (= "C10-NO-OUTCOME" (get-in bad-own-ver [:diagnostics 0 :rule])))
        (is (= :rejected (:status bad-join)))
        (is (= "C10-NO-OUTCOME" (get-in bad-join [:diagnostics 0 :rule])))))

    (testing "erased runtime checks fail C10-OPTIMIZATION and 5th outcome fails C10-NO-OUTCOME"
      (let [erased-rt (assoc safety :runtime-checks [])
            erased-ver (invoke-c10 'sh11-verify-module-safety-result
                                   [effected effect-verification owned ownership-verification erased-rt])
            fifth-out (assoc-in safety [:outcomes sample-node-id :outcome] :assumed-safe)
            fifth-ver (invoke-c10 'sh11-verify-module-safety-result
                                  [effected effect-verification owned ownership-verification fifth-out])]
        (is (= :rejected (:status erased-ver)))
        (is (= "C10-OPTIMIZATION" (get-in erased-ver [:diagnostics 0 :rule])))
        (is (= :rejected (:status fifth-ver)))
        (is (= "C10-NO-OUTCOME" (get-in fifth-ver [:diagnostics 0 :rule])))))

    (testing "disallowed unsafe island, missing capability, forbidden profile check, and unchecked numeric fail"
      (let [island-eff (assoc-in effected [:effect-graph :nodes sample-node-id :unsafe-island]
                                 {:audit-id "a1" :owner "o" :reason :raw})
            island-res (invoke-c10 'sh11-build-module-safety-result
                                   [island-eff (rebind effect-verification island-eff)
                                    owned ownership-verification])
            cap-eff (assoc-in effected [:call-type-facts 0 :capabilities] [:fs/read])
            cap-res (invoke-c10 'sh11-build-module-safety-result
                                [cap-eff (rebind effect-verification cap-eff)
                                 owned ownership-verification])
            formal-eff (assoc-in effected [:module :profile] :formal)
            formal-owned (assoc-in owned [:module :profile] :formal)
            formal-res (invoke-c10 'sh11-build-module-safety-result
                                   [formal-eff (rebind effect-verification formal-eff)
                                    formal-owned (rebind ownership-verification formal-owned)])
            wrap-eff (assoc-in effected [:call-type-facts 0 :fact-id-request :application :overflow-mode]
                               :unchecked-wrap)
            wrap-res (invoke-c10 'sh11-build-module-safety-result
                                 [wrap-eff (rebind effect-verification wrap-eff)
                                  owned ownership-verification])]
        (is (= :rejected (:status island-res)))
        (is (= "C10-UNSAFE" (get-in island-res [:diagnostics 0 :rule])))
        (is (= :rejected (:status cap-res)))
        (is (= "C10-CAPABILITY" (get-in cap-res [:diagnostics 0 :rule])))
        (is (= :rejected (:status formal-res)))
        (is (= "C10-CHECK" (get-in formal-res [:diagnostics 0 :rule])))
        (is (= :rejected (:status wrap-res)))
        (is (= "C10-NUMERIC" (get-in wrap-res [:diagnostics 0 :rule])))))))
