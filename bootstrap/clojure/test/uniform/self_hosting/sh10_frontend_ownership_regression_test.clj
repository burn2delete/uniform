(ns uniform.self-hosting.sh10-frontend-ownership-regression-test
  "Regression tests for Milestone 2A SH-10 / C9 module-level ownership analysis
  over verified SH-09 body-effect products."
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]))

(def ^:private c9-plan
  (delay
    (let [source-path (kernel-support/path "language/compiler/src/uniform/compiler/c9_ownership_checker_engine.uform")
          source-text (slurp source-path :encoding "UTF-8")
          emitter (:emitter (bootstrap/c-backend-stage2-plan-emitter-source-rule! source-path :jvm))]
      (bootstrap/p15-s23-stage2-compiler-artifact-plan emitter source-path source-text))))

(defn- invoke-c9
  [function arguments]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh10-frontend-ownership-regression
    :compiler-artifact-plan? true}
   @c9-plan
   function
   arguments))

(defn- current-c8-products
  [virtual-name source-text]
  (let [temp-dir (.toFile (java.nio.file.Files/createTempDirectory
                           "sh10-frontend-regression"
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
        {:effected effected
         :effect-verification effect-ver})
      (finally
        (.delete source-file)
        (.delete temp-dir)))))

(def ^:private accepted-ownership-source
  (str
   "(ns uniform.sh10-frontend-regression\n"
   "  (:profile :meta)\n"
   "  (:target :jvm)\n"
   "  (:effects #{:memory/allocate})\n"
   "  (:capabilities #{})\n"
   "  (:safety :safe)\n"
   "  (:exports [build-summary sum-steps]))\n\n"
   "(defn sum-steps ^CompilerDatum [^CompilerDatum value]\n"
   "  (if (= :map (native-value-kind value))\n"
   "    (loop [remaining (native-map-entry-list value)\n"
   "           acc (native-first-datum [{}])]\n"
   "      (if (= (native-collection-count remaining) 0)\n"
   "        acc\n"
   "        (recur (native-rest-list remaining)\n"
   "               (native-first-datum remaining))))\n"
   "    (native-first-datum [{}])))\n\n"
   "(defn build-summary ^CompilerDatum [^CompilerDatum value ^CompilerDatum k]\n"
   "  (let [resolved (sum-steps value)\n"
   "        entry (if (= :map (native-value-kind resolved))\n"
   "                (native-data-map-assoc [resolved k value])\n"
   "                (native-first-datum [{}]))]\n"
   "    entry))\n"))

(def ^:private baseline-products
  (delay
    (current-c8-products "sh10-accepted.uform" accepted-ownership-source)))

(defn- rebind-effected
  [effect-verification updated-effected]
  (assoc effect-verification
         :expected updated-effected
         :candidate updated-effected))

(deftest sh10-module-ownership-accepts-verified-frontend-module
  (let [{:keys [effected effect-verification]} @baseline-products
        _ (is (= :accepted (:status effected)) (pr-str (:diagnostics effected)))
        _ (is (= :passed (:status effect-verification)) (pr-str (:diagnostics effect-verification)))
        owned (invoke-c9 'sh10-build-module-ownership-result [effected effect-verification])
        own-ver (invoke-c9 'sh10-verify-module-ownership-result [effected effect-verification owned])
        graph (:ownership-graph owned)
        effect-nodes (get-in effected [:effect-graph :nodes])
        effect-fns (get-in effected [:effect-graph :functions])]
    (is (= :accepted (:status owned)) (pr-str (:diagnostics owned)))
    (is (= :uniform/sh10-authenticated-module-ownership-core-template (:artifact owned)))
    (is (= :uniform/ownership-analysis (:artifact graph)))
    (is (= :passed (:status own-ver)))
    (is (= (set (keys effect-nodes)) (set (keys (:owners graph)))))
    (is (= (set (keys effect-nodes)) (set (keys (:lifetimes graph)))))
    (is (= (count (:local-binding-facts effected)) (count (:local-owners graph))))
    (is (= (set (keys effect-fns)) (set (keys (:functions graph)))))
    (is (pos? (count (:allocations graph))))
    (is (every? #(= :persistent-immutable (:ownership %))
                (vals (:allocations graph))))
    (is (= [] (:diagnostics graph)))))

(deftest sh10-module-ownership-rejects-tampered-and-unsupported-inputs
  (let [{:keys [effected effect-verification]} @baseline-products
        owned (invoke-c9 'sh10-build-module-ownership-result [effected effect-verification])
        sample-node-id (first (keys (get-in effected [:effect-graph :nodes])))]
    (testing "tampered upstream verification and substituted ownership candidate fail closed"
      (let [bad-status (invoke-c9 'sh10-build-module-ownership-result
                                  [effected (assoc effect-verification :status :rejected)])
            bad-candidate (invoke-c9 'sh10-build-module-ownership-result
                                     [effected (assoc effect-verification :candidate {})])
            tampered-own (assoc-in owned [:ownership-graph :owners] {})
            bad-verify (invoke-c9 'sh10-verify-module-ownership-result
                                  [effected effect-verification tampered-own])]
        (is (= :rejected (:status bad-status)))
        (is (= "C9-UNSAFE" (get-in bad-status [:diagnostics 0 :rule])))
        (is (= :rejected (:status bad-candidate)))
        (is (= "C9-UNSAFE" (get-in bad-candidate [:diagnostics 0 :rule])))
        (is (= :rejected (:status bad-verify)))))

    (testing "unsupported ownership effect regimes fail with specific C9 rules"
      (doseq [[effect expected-rule] [[:memory/mutate "C9-MUT-ALIAS"]
                                      [:memory/region "C9-REGION-ESCAPE"]
                                      [:memory/arena "C9-ARENA-GENERATION"]
                                      [:resource/linear "C9-LINEAR-LEAK"]
                                      [:io/write "C9-UNSAFE"]]]
        (let [mut-eff (assoc-in effected [:effect-graph :nodes sample-node-id :direct] #{effect})
              mut-ver (rebind-effected effect-verification mut-eff)
              res (invoke-c9 'sh10-build-module-ownership-result [mut-eff mut-ver])]
          (is (= :rejected (:status res)))
          (is (= expected-rule (get-in res [:diagnostics 0 :rule]))))))

    (testing "dangling local initializer rejects L10-UNINIT-READ and dangling deps/type reject C9-UNSAFE"
      (let [dangling-local-eff (assoc-in effected [:local-binding-facts 0 :initializer-node-id]
                                         "sha256:0000000000000000000000000000000000000000000000000000000000000000")
            local-res (invoke-c9 'sh10-build-module-ownership-result
                                 [dangling-local-eff (rebind-effected effect-verification dangling-local-eff)])
            dangling-dep-eff (assoc-in effected [:effect-graph :nodes sample-node-id :dependencies]
                                       ["sha256:0000000000000000000000000000000000000000000000000000000000000000"])
            dep-res (invoke-c9 'sh10-build-module-ownership-result
                               [dangling-dep-eff (rebind-effected effect-verification dangling-dep-eff)])
            missing-type-eff (update effected :type-table dissoc sample-node-id)
            type-res (invoke-c9 'sh10-build-module-ownership-result
                                [missing-type-eff (rebind-effected effect-verification missing-type-eff)])]
        (is (= :rejected (:status local-res)))
        (is (= "L10-UNINIT-READ" (get-in local-res [:diagnostics 0 :rule])))
        (is (= :rejected (:status dep-res)))
        (is (= "C9-UNSAFE" (get-in dep-res [:diagnostics 0 :rule])))
        (is (= :rejected (:status type-res)))
        (is (= "C9-UNSAFE" (get-in type-res [:diagnostics 0 :rule])))))))
