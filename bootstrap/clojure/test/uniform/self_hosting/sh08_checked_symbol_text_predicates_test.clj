(ns uniform.self-hosting.sh08-checked-symbol-text-predicates-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as bootstrap]
            [uniform.self-hosting.sh08-function-call-kernel-support :as kernel-support]))

(defn- repository-root []
  (let [resource
        (io/resource
         "uniform/self_hosting/sh08_checked_symbol_text_predicates_test.clj")]
    (when-not resource
      (throw
       (ex-info "SH-08 checked symbol text predicates test source is absent"
                {:id "STD08-C7-SYMBOL-TEXT-TEST-SOURCE"})))
    (loop [candidate (.getParent (.toPath (io/file (.toURI resource))))]
      (cond
        (nil? candidate)
        (throw
         (ex-info "Repository root could not be located"
                  {:id "STD08-C7-SYMBOL-TEXT-REPOSITORY-ROOT"}))
        (.isFile (.toFile (.resolve candidate "deps.edn")))
        candidate
        :else
        (recur (.getParent candidate))))))

(def ^:private root (delay (repository-root)))

(defn- stage2-plan [prefix source-text]
  (let [temp (java.io.File/createTempFile prefix ".uform")]
    (try
      (spit temp source-text :encoding "UTF-8")
      (let [emitter (:emitter
                     (bootstrap/c-backend-stage2-plan-emitter-source-rule!
                      (.getCanonicalPath temp) :jvm))]
        (bootstrap/p15-s23-stage2-compiler-artifact-plan
         emitter (.getCanonicalPath temp) source-text))
      (finally
        (.delete temp)))))

(defn- exec-stage2 [plan fn-sym args]
  (bootstrap/p15-s23-stage2-runtime-execute-function
   {:engine :uniform-sh08-checked-symbol-text-test
    :compiler-artifact-plan? true}
   plan fn-sym args))

(defn- source-function-request [prefix source-text]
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
        (with-bindings {(requiring-resolve 'uniform.bootstrap/*p15-s23-stage2-compiler-artifact-binding*) emitter
                        (requiring-resolve 'uniform.bootstrap/*application-reader-owner*) (atom nil)}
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

(deftest sh08-checked-symbol-and-text-predicates-runtime-and-c7
  (let [source-text
        (str "(ns self-hosting.sh08.symbol-text-predicates\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [check-unqualified check-qualified check-signed-int check-map-assoc]))\n\n"
             "(defn check-unqualified ^Bool [^CompilerDatum sym]\n"
             "  (unqualified-symbol? sym))\n\n"
             "(defn check-qualified ^Bool [^CompilerDatum entry]\n"
             "  (qualified-symbol-match-entry? entry))\n\n"
             "(defn check-signed-int ^Bool [^CompilerDatum s]\n"
             "  (canonical-signed-integer-string? s))\n\n"
             "(defn check-map-assoc ^CompilerDatum [^CompilerDatum m ^CompilerDatum k ^CompilerDatum v]\n"
             "  (native-data-map-assoc [m k v]))\n")
        plan (stage2-plan "sh08-symbol-text-rt-" source-text)
        request (source-function-request "sh08-symbol-text-c7-" source-text)
        c7-result (kernel-support/invoke-c7 'sh08-function-type-core-artifact [request])
        c7-verify (kernel-support/invoke-c7 'sh08-verify-function-type-result [request c7-result])
        negative-source
        (str "(ns self-hosting.sh08.symbol-text-predicates-neg\n"
             "  (:profile :meta) (:target :jvm)\n"
             "  (:effects #{}) (:capabilities #{}) (:safety :safe)\n"
             "  (:exports [bad-call]))\n\n"
             "(defn bad-call ^Bool []\n"
             "  (canonical-signed-integer-string? 42))\n")
        negative-result
        (kernel-support/invoke-c7
         'sh08-function-type-core-artifact
         [(source-function-request "sh08-symbol-text-neg-" negative-source)])]
    (testing "Stage2 runtime semantics match exact symbol and integer-string rules"
      (is (true? (exec-stage2 plan 'check-unqualified ['alias])))
      (is (false? (exec-stage2 plan 'check-unqualified ['ns/name])))
      (is (false? (exec-stage2 plan 'check-unqualified ["alias"])))
      (is (false? (exec-stage2 plan 'check-unqualified [nil])))
      (is (true? (exec-stage2 plan 'check-qualified [['foo/bar 'foo 'bar]])))
      (is (false? (exec-stage2 plan 'check-qualified [['foo/bar 'baz 'bar]])))
      (is (false? (exec-stage2 plan 'check-qualified [['foo 'foo 'bar]])))
      (is (false? (exec-stage2 plan 'check-qualified [["foo/bar" 'foo 'bar]])))
      (is (false? (exec-stage2 plan 'check-qualified [['foo/bar 'foo]])))
      (is (true? (exec-stage2 plan 'check-signed-int ["0"])))
      (is (true? (exec-stage2 plan 'check-signed-int ["-123"])))
      (is (true? (exec-stage2 plan 'check-signed-int ["9876543210"])))
      (is (false? (exec-stage2 plan 'check-signed-int ["-0"])))
      (is (false? (exec-stage2 plan 'check-signed-int ["01"])))
      (is (false? (exec-stage2 plan 'check-signed-int ["-01"])))
      (is (false? (exec-stage2 plan 'check-signed-int [""])))
      (is (false? (exec-stage2 plan 'check-signed-int ["12\n"])))
      (is (false? (exec-stage2 plan 'check-signed-int [42])))
      (is (= {:a 1 :b 2} (exec-stage2 plan 'check-map-assoc [{:a 1} :b 2])))
      (is (= {:a 99} (exec-stage2 plan 'check-map-assoc [{:a 1} :a 99])))
      (is (= "L2-BUILTIN-ERROR"
             (try
               (exec-stage2 plan 'check-map-assoc [[1 2] :a 3])
               nil
               (catch clojure.lang.ExceptionInfo ex
                 (:id (ex-data ex)))))))
    (testing "C7 accepts checked symbol/text predicates on CompilerDatum arguments"
      (is (= :accepted (:status c7-result)) (pr-str (:diagnostics c7-result)))
      (is (= :passed (:status c7-verify))))
    (testing "C7 rejects non-CompilerDatum integer literal operand with C7-TYPE-MISMATCH"
      (is (= :rejected (:status negative-result)))
      (is (= "C7-TYPE-MISMATCH" (get-in negative-result [:diagnostics 0 :rule])))
      (is (= :string-predicate-operand-type-required
             (get-in negative-result [:diagnostics 0 :reason]))))))
