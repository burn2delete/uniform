(ns uniform.self-hosting.sh08-declared-recursive-sccs-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]))

(defn- repository-root []
  (let [resource
        (io/resource
         "uniform/self_hosting/sh08_declared_recursive_sccs_test.clj")]
    (when-not resource
      (throw
       (ex-info "SH-08 declared recursive SCCs test source is absent"
                {:id "STD08-C7-DECLARED-SCCS-TEST-SOURCE"})))
    (loop [candidate (.getParent (.toPath (io/file (.toURI resource))))]
      (cond
        (nil? candidate)
        (throw
         (ex-info "Repository root could not be located"
                  {:id "STD08-C7-DECLARED-SCCS-REPOSITORY-ROOT"}))
        (.isFile (.toFile (.resolve candidate "deps.edn")))
        candidate
        :else
        (recur (.getParent candidate))))))

(def ^:private root (delay (repository-root)))

(defn- invoke-c7 [function arguments]
  (kernel-support/invoke-c7 function arguments))

(defn- source-function-request
  [prefix source-text]
  (let [temp (java.io.File/createTempFile prefix ".uform")]
    (try
      (spit temp source-text :encoding "UTF-8")
      (let [source-path (.getCanonicalPath temp)
            emitter (bootstrap/p15-s23-stage2-current-expression-development-binding!
                     (str (.resolve @root "bootstrap/uniform/p15_s23/emitter.uform")))
            reader (str (.resolve @root "bootstrap/uniform/src/uniform/bootstrap/reader.uform"))
            syntax (str (.resolve @root "bootstrap/uniform/src/uniform/bootstrap/syntax.uform"))
            invocation {:reader-source-path reader
                        :authenticated-envelope-options {:source :development-current}
                        :syntax-source-selection {:schema :uniform/sh04-development-syntax-selection-v1
                                                  :source-path syntax}
                        :macro-source-mode :development-current}]
        (with-bindings {(requiring-resolve 'uniform.bootstrap/*p15-s23-stage2-compiler-artifact-binding*) emitter}
          (let [resolution (bootstrap/compiler-c5-resolution-source-artifact
                            source-path source-text
                            {:artifact :uniform/sh06-module-inputs :schema-version 1 :module-artifacts []}
                            reader invocation)
                core (bootstrap/sh07-core-from-resolution-artifact resolution invocation)
                report (bootstrap/sh07-core-artifact-verification core invocation)
                _ (when-not (= :passed (:status report))
                    (throw (ex-info "SH-07 source verification failed"
                                    {:source-path source-path :report report})))
                coordinator (kernel-support/coordinator-verification core report)
                context (kernel-support/b47-context core report coordinator)]
            {:canonical-core-artifact (:canonical-core-artifact context)
             :b47-context context
             :coordinator-verification coordinator})))
      (finally
        (.delete temp)))))

(deftest sh08-declared-recursive-sccs-type-checking
  (let [positive-source
        (str "(ns self-hosting.sh08.declared-mutual-positive\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [even-ish odd-ish step-datum run-mutual run-datum]))\n\n"
             "(defn even-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step\n"
             "    true\n"
             "    (odd-ish true n)))\n\n"
             "(defn odd-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step\n"
             "    false\n"
             "    (even-ish true n)))\n\n"
             "(defn step-datum ^CompilerDatum [^CompilerDatum d ^Bool done?]\n"
             "  (if done?\n"
             "    d\n"
             "    (step-datum (native-first-datum [d]) true)))\n\n"
             "(defn run-mutual ^Bool [^I64 n]\n"
             "  (even-ish false n))\n\n"
             "(defn run-datum ^CompilerDatum []\n"
             "  (step-datum (native-first-datum [{:ok true}]) false))\n")
        positive-request (source-function-request
                          "sh08-declared-mutual-positive-"
                          positive-source)
        positive-result (invoke-c7 'sh08-function-type-core-artifact [positive-request])
        positive-proof (:recursive-proof positive-result)
        positive-verify (invoke-c7 'sh08-verify-function-type-result
                                   [positive-request positive-result])
        tampered-result (assoc-in positive-result
                                  [:recursive-proof :members 0 :declared-return-type]
                                  :uniform.type/string)
        missing-return-source
        (str "(ns self-hosting.sh08.declared-mutual-missing-return\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [even-ish odd-ish]))\n\n"
             "(defn even-ish [^Bool step ^I64 n]\n"
             "  (if step true (odd-ish true n)))\n\n"
             "(defn odd-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step false (even-ish true n)))\n")
        missing-return-result
        (invoke-c7 'sh08-function-type-core-artifact
                   [(source-function-request
                     "sh08-declared-mutual-missing-return-"
                     missing-return-source)])
        return-mismatch-source
        (str "(ns self-hosting.sh08.declared-mutual-return-mismatch\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [even-ish odd-ish]))\n\n"
             "(defn even-ish ^Bool [^Bool step ^I64 n]\n"
             "  (do\n"
             "    (if step false (odd-ish true n))\n"
             "    \"wrong\"))\n\n"
             "(defn odd-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step false (even-ish true n)))\n")
        return-mismatch-result
        (invoke-c7 'sh08-function-type-core-artifact
                   [(source-function-request
                     "sh08-declared-mutual-return-mismatch-"
                     return-mismatch-source)])
        arg-mismatch-source
        (str "(ns self-hosting.sh08.declared-mutual-arg-mismatch\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [even-ish odd-ish bad-caller]))\n\n"
             "(defn even-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step true (odd-ish true n)))\n\n"
             "(defn odd-ish ^Bool [^Bool step ^I64 n]\n"
             "  (if step false (even-ish true n)))\n\n"
             "(defn bad-caller ^Bool []\n"
             "  (even-ish false \"not-an-int\"))\n")
        arg-mismatch-result
        (invoke-c7 'sh08-function-type-core-artifact
                   [(source-function-request
                     "sh08-declared-mutual-arg-mismatch-"
                     arg-mismatch-source)])]
    (testing "annotated mutual recursion and multi-SCC CompilerDatum recursion pass"
      (is (= :accepted (:status positive-result)) (pr-str (:diagnostics positive-result)))
      (is (= :declared-recursive-sccs-value (:scope positive-result)))
      (is (= :uniform/sh08-declared-recursive-sccs-proof-v1 (:domain positive-proof)))
      (is (= 3 (count (:members positive-proof))))
      (is (= :passed (:status positive-verify)))
      (is (= :rejected
             (:status
              (invoke-c7 'sh08-verify-function-type-result
                         [positive-request tampered-result])))))
    (testing "unannotated mutual recursion still fails with C7-ANNOTATION"
      (is (= :rejected (:status missing-return-result)))
      (is (= "C7-ANNOTATION" (get-in missing-return-result [:diagnostics 0 :rule])))
      (is (= :mutual-recursion-unsupported
             (get-in missing-return-result [:diagnostics 0 :actual-type]))))
    (testing "declared mutual recursion rejects body return type mismatch"
      (is (= :rejected (:status return-mismatch-result)))
      (is (= "C7-TYPE-MISMATCH" (get-in return-mismatch-result [:diagnostics 0 :rule])))
      (is (= :function-result-type-mismatch
             (get-in return-mismatch-result [:diagnostics 0 :reason]))))
    (testing "declared mutual recursion rejects call argument type mismatch"
      (is (= :rejected (:status arg-mismatch-result)))
      (is (= "C7-TYPE-MISMATCH" (get-in arg-mismatch-result [:diagnostics 0 :rule])))
      (is (= :call-argument-type-mismatch
             (get-in arg-mismatch-result [:diagnostics 0 :reason]))))))
