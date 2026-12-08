(ns uniform.self-hosting.sh21-frontend-meta-legality-regression-test
  "Regression tests for Milestone 4A SH-21 live meta-compiler legality
  verification over real authenticated frontend -> Core -> ELF64/B13 artifacts."
  (:require [clojure.test :refer [deftest is testing]]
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
(def ^:private b13-plan (delay (compile-plan "language/compiler/src/uniform/backend/b13_artifact_emission_and_provenance.uform")))
(def ^:private sh21-plan (delay (compile-plan "bootstrap/uniform/src/uniform/self_hosting/meta_compiler_legality.uform")))

(defn- invoke-plan [plan-delay engine function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine engine :compiler-artifact-plan? true}
   @plan-delay function arguments))

(defn- current-meta-pipeline-products [virtual-name source-text]
  (let [temp-dir (.toFile (Files/createTempDirectory
                           "sh21-meta-legality-regression"
                           (make-array java.nio.file.attribute.FileAttribute 0)))
        source-file (java.io.File. temp-dir virtual-name)
        _ (spit source-file source-text :encoding "UTF-8")
        source-path (.getCanonicalPath source-file)
        source-bytes (Files/readAllBytes (.toPath source-file))
        source-sha256 (probe/sha256 source-bytes)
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
            owned (invoke-plan c9-plan :sh21-c9 'sh10-build-module-ownership-result [effected effect-ver])
            own-ver (invoke-plan c9-plan :sh21-c9 'sh10-verify-module-ownership-result [effected effect-ver owned])
            safety (invoke-plan c10-plan :sh21-c10 'sh11-build-module-safety-result [effected effect-ver owned own-ver])
            safety-ver (invoke-plan c10-plan :sh21-c10 'sh11-verify-module-safety-result [effected effect-ver owned own-ver safety])
            mir (invoke-plan c11-plan :sh21-c11 'sh12-build-module-mir-result [effected effect-ver owned own-ver safety safety-ver])
            mir-ver (invoke-plan c11-plan :sh21-c11 'sh12-verify-module-mir-result [effected effect-ver owned own-ver safety safety-ver mir])
            opt (invoke-plan c13-plan :sh21-c13 'sh16-optimize-module-mir-result [mir mir-ver])
            opt-ver (invoke-plan c13-plan :sh21-c13 'sh16-verify-module-mir-result [mir mir-ver opt])
            llvm (invoke-plan b3-plan :sh21-b3 'b3-build-module-llvm-result [opt opt-ver])
            llvm-ver (invoke-plan b3-plan :sh21-b3 'b3-verify-module-llvm-result [opt opt-ver llvm])
            ir-file (java.io.File. temp-dir "mod.ll")
            obj-file (java.io.File. temp-dir "mod.o")
            elf-rec (probe/emit-and-verify-elf64-object! llvm {:ir-file ir-file :obj-file obj-file})
            bundle (invoke-plan b13-plan :sh21-b13 'sh20-build-module-artifact-bundle [llvm llvm-ver elf-rec])
            bundle-ver (invoke-plan b13-plan :sh21-b13 'sh20-verify-module-artifact-bundle [llvm llvm-ver elf-rec bundle])]
        (is (= :passed (:status bundle-ver)))
        {:core core
         :elf-result {:elf-record elf-rec :bundle bundle :verification bundle-ver}
         :source-sha256 source-sha256
         :source-bytes (alength ^bytes source-bytes)})
      (finally
        (doseq [f (.listFiles temp-dir)] (.delete f))
        (.delete temp-dir)))))

(def ^:private meta-module-source
  (str
   "(ns uniform.sh21-meta-regression\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [check-entry]))\n\n"
   "(defn check-entry ^CompilerDatum [^CompilerDatum value]\n"
   "  (native-first-datum [value]))\n"))

(def ^:private baseline-products
  (delay
    (current-meta-pipeline-products "sh21-meta-accepted.uform" meta-module-source)))

(defn- check-program [program]
  (invoke-plan sh21-plan :uniform-sh21-meta-legality-regression 'sh21-check-program [program]))

(defn- verify-program [program candidate]
  (invoke-plan sh21-plan :uniform-sh21-meta-legality-regression 'sh21-verify-result [program candidate]))

(deftest sh21-live-meta-module-and-topological-cohort-graph-pass
  (let [{:keys [core elf-result source-sha256 source-bytes]} @baseline-products
        mod-a (probe/build-sh21-meta-module
               {:component-id :authenticated-envelope
                :source-path "language/compiler/src/uniform/compiler/authenticated_envelope.uform"}
               core elf-result source-sha256 source-bytes #{:authenticated-envelope})
        mod-b (assoc (probe/build-sh21-meta-module
                      {:component-id :bootstrap-reader
                       :source-path "bootstrap/uniform/src/uniform/bootstrap/reader.uform"}
                      core elf-result source-sha256 source-bytes #{:authenticated-envelope :bootstrap-reader})
                     :dependencies [:authenticated-envelope])
        single-program {:artifact :uniform/sh21-meta-program
                        :program-id "uniform:sh21-regression:single"
                        :hermetic true
                        :module-order [:authenticated-envelope]
                        :modules [mod-a]}
        single-res (check-program single-program)
        single-ver (verify-program single-program single-res)
        cohort-program {:artifact :uniform/sh21-meta-program
                        :program-id "uniform:sh21-regression:cohort"
                        :hermetic true
                        :module-order [:authenticated-envelope :bootstrap-reader]
                        :modules [mod-a mod-b]}
        cohort-res (check-program cohort-program)
        cohort-ver (verify-program cohort-program cohort-res)]
    (testing "single real meta module passes sh21-check-program and sh21-verify-result"
      (is (= :accepted (:status single-res)))
      (is (= :meta (:profile single-res)))
      (is (true? (:hermetic single-res)))
      (is (false? (:ambient-authority single-res)))
      (is (= 1 (:module-count single-res)))
      (is (= 0 (:dependency-count single-res)))
      (is (= :passed (:status single-ver))))
    (testing "topological 2-module cohort graph passes and non-topological/cyclic graphs reject"
      (is (= :accepted (:status cohort-res)))
      (is (= 2 (:module-count cohort-res)))
      (is (= 1 (:dependency-count cohort-res)))
      (is (true? (get-in cohort-res [:dependency-graph :acyclic])))
      (is (= :passed (:status cohort-ver)))
      (let [reversed (check-program (assoc cohort-program
                                           :module-order [:bootstrap-reader :authenticated-envelope]
                                           :modules [mod-b mod-a]))
            cyclic (check-program (assoc cohort-program
                                         :modules [(assoc mod-a :dependencies [:bootstrap-reader]) mod-b]))]
        (is (= :rejected (:status reversed)))
        (is (= "P3-PASS-CONTRACT" (get-in reversed [:diagnostics 0 :rule])))
        (is (= :module-order-not-topological (get-in reversed [:diagnostics 0 :reason])))
        (is (= :rejected (:status cyclic)))
        (is (= "P3-PASS-CONTRACT" (get-in cyclic [:diagnostics 0 :rule])))
        (is (= :compiler-module-dependency-cycle (get-in cyclic [:diagnostics 0 :reason])))))
    (testing "run-cohort-meta-legality! emits sh21-meta-legality.edn cleanly"
      (let [emit-dir (.toFile (Files/createTempDirectory
                               "sh21-emit-dir"
                               (make-array java.nio.file.attribute.FileAttribute 0)))]
        (try
          (let [out (probe/run-cohort-meta-legality!
                     @sh21-plan "uniform:sh21-emit-test" [mod-a mod-b] emit-dir
                     :bootstrap-reader (fn [_] nil))
                written (clojure.edn/read-string (slurp (java.io.File. emit-dir "sh21-meta-legality.edn")))]
            (is (= :accepted (get-in out [:result :status])))
            (is (= :passed (get-in out [:verification :status])))
            (is (= :accepted (get-in written [:result :status])))
            (is (= :passed (get-in written [:verification :status]))))
          (finally
            (.delete (java.io.File. emit-dir "sh21-meta-legality.edn"))
            (.delete emit-dir)))))))

(deftest sh21-enforces-all-nine-p3-diagnostic-rules-on-live-modules
  (let [{:keys [core elf-result source-sha256 source-bytes]} @baseline-products
        base-mod (probe/build-sh21-meta-module
                  {:component-id :authenticated-envelope
                   :source-path "language/compiler/src/uniform/compiler/authenticated_envelope.uform"}
                  core elf-result source-sha256 source-bytes #{:authenticated-envelope})
        base-prog {:artifact :uniform/sh21-meta-program
                   :program-id "uniform:sh21-regression:negatives"
                   :hermetic true
                   :module-order [:authenticated-envelope]
                   :modules [base-mod]}
        base-res (check-program base-prog)
        cases [[(assoc base-prog :hermetic false)
                "P3-HERMETIC" :hermetic-mode-required]
               [(assoc base-prog :modules [(assoc base-mod :effects :not-a-set)])
                "P3-BUILD-EFFECT" :effect-set-required]
               [(assoc base-prog :modules [(assoc base-mod :effects #{:memory/allocate :network/http})])
                "P3-HERMETIC" :effect-not-allowed-in-hermetic-meta]
               [(assoc base-prog :modules [(assoc base-mod :effects #{:compiler/read-ir} :capabilities #{})])
                "P3-COMPILER-CAPABILITY" :effect-capability-set-mismatch]
               [(assoc base-prog :modules [(assoc base-mod :profile :hosted)])
                "P3-GENERATED-PROFILE" :compiler-module-profile-must-be-meta]
               [(assoc base-prog :modules [(assoc-in base-mod [:pass-contract :invalidates] #{:source-spans})])
                "P3-FACT-INVALIDATION" :preserved-and-invalidated-fact-overlap]
               [(assoc base-prog :modules [(assoc-in base-mod [:generated-code 0 :recheck-required] false)])
                "P3-GENERATED-PROFILE" :generated-code-recheck-required]
               [(assoc base-prog :modules [(update-in base-mod [:generated-code 0] dissoc :safety-provenance)])
                "P3-GENERATED-SAFETY" :generated-safety-provenance-required]
               [(assoc base-prog :modules [(assoc base-mod :compile-time-captures [:ambient-secret])])
                "P3-PHASE" :runtime-value-captured-at-compile-time]
               [(assoc base-prog :modules [(assoc base-mod :origin-chain [])])
                "P3-SOURCE-MAP" :module-origin-chain-required]]]
    (is (= :accepted (:status base-res)))
    (doseq [[bad-prog expected-rule expected-reason] cases]
      (let [res (check-program bad-prog)]
        (is (= :rejected (:status res)) [expected-rule expected-reason])
        (is (= expected-rule (get-in res [:diagnostics 0 :rule])) expected-reason)
        (is (= expected-reason (get-in res [:diagnostics 0 :reason])) expected-rule)))
    (let [tampered-ver (verify-program base-prog (assoc base-res :program-id "tampered"))]
      (is (= :rejected (:status tampered-ver)))
      (is (= "P3-PASS-CONTRACT" (get-in tampered-ver [:diagnostics 0 :rule])))
      (is (= :meta-legality-result-substitution (get-in tampered-ver [:diagnostics 0 :reason]))))))
