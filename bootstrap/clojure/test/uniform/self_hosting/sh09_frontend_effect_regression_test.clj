(ns uniform.self-hosting.sh09-frontend-effect-regression-test
  "Regression tests for SH-09 / C8 frontend parity fixes on Uniform compiler and
  bootstrap components (:declared-recursive-sccs-value, native-data-map-assoc,
  qualified ns/name definitions, checked text predicates, and tamper rejection)."
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]))

(defn- current-c8-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (java.nio.file.Files/createTempDirectory
                           "sh09-frontend-regression"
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
                                            typed verification binding effected)]
        {:request request
         :typed typed
         :verification verification
         :binding binding
         :effected effected
         :effect-verification effect-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private accepted-regression-source
  (str
   "(ns uniform.sh09-frontend-regression\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [even-depth? odd-depth? assoc-datum check-text-preds]))\n\n"
   "(defn reg/qualified-private ^Bool [^Bool flag]\n"
   "  flag)\n\n"
   "(defn even-depth? ^Bool [^Bool flag]\n"
   "  (if flag\n"
   "    true\n"
   "    (odd-depth? true)))\n\n"
   "(defn odd-depth? ^Bool [^Bool flag]\n"
   "  (if flag\n"
   "    false\n"
   "    (even-depth? true)))\n\n"
   "(defn assoc-datum ^CompilerDatum [^CompilerDatum m ^CompilerDatum k ^CompilerDatum v]\n"
   "  (if (= :map (native-value-kind m))\n"
   "    (native-data-map-assoc [m k v])\n"
   "    (native-first-datum [{}])))\n\n"
   "(defn check-text-preds ^Bool [^CompilerDatum x]\n"
   "  (if (unqualified-symbol? x)\n"
   "    (reg/qualified-private true)\n"
   "    (if (qualified-symbol-match-entry? x)\n"
   "      true\n"
   "      (canonical-signed-integer-string? x))))\n"))

(def ^:private undeclared-alloc-source
  (str
   "(ns uniform.sh09-frontend-undeclared\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [assoc-datum]))\n\n"
   "(defn assoc-datum ^CompilerDatum [^CompilerDatum m ^CompilerDatum k ^CompilerDatum v]\n"
   "  (if (= :map (native-value-kind m))\n"
   "    (native-data-map-assoc [m k v])\n"
   "    (native-first-datum [{}])))\n"))

(deftest sh09-frontend-effect-parity-acceptance
  (let [{:keys [typed binding effected effect-verification]}
        (current-c8-products "accepted-regression.uform"
                             accepted-regression-source)
        graph (:effect-graph effected)
        functions (into {} (map (juxt :definition-name identity)
                                (:function-type-table typed)))]
    (is (= :accepted (:status typed)))
    (is (= :uniform/sh08-declared-recursive-sccs-proof-v1
           (get-in typed [:identity-input :recursive-proof :domain])))
    (is (= :accepted (:status effected)) (pr-str (:diagnostics effected)))
    (is (= :passed (:status effect-verification)))
    (is (contains? (get-in graph [:functions
                                   (get-in functions ['assoc-datum :function-id])
                                   :inferred])
                   :memory/allocate))
    (is (= #{} (get-in graph [:functions
                              (get-in functions ['check-text-preds :function-id])
                              :inferred])))))

(deftest sh09-frontend-effect-parity-tamper-and-undeclared-rejection
  (let [accepted (current-c8-products "accepted-regression-neg.uform"
                                      accepted-regression-source)
        {:keys [typed verification binding effected]} accepted
        graph (:effect-graph effected)
        functions (into {} (map (juxt :definition-name identity)
                                (:function-type-table typed)))
        assoc-id (get-in functions ['assoc-datum :function-id])
        tampered (assoc-in graph [:functions assoc-id :inferred] #{})
        resealed (kernel-support/reseal-effect-graph effected tampered)
        tamper-ver (kernel-support/leaf 'verify-body-effect-result
                                        typed verification binding resealed)
        undeclared (current-c8-products "undeclared-alloc.uform"
                                        undeclared-alloc-source)]
    (is (= :rejected (:status tamper-ver)))
    (is (= :rejected (get-in undeclared [:effected :status])))
    (is (= "C8-UNDECLARED"
           (get-in undeclared [:effected :diagnostics 0 :rule])))
    (is (= :memory/allocate
           (get-in undeclared [:effected :diagnostics 0 :effect])))))
