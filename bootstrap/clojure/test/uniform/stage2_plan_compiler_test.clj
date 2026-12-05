(ns uniform.stage2-plan-compiler-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap :as b]
            [uniform.c2-artifact-identity.canonical :as canonical]
            [uniform.digest :as digest]
            [uniform.runtime :as runtime]
            [uniform.stage2-plan-compiler :as compiler]))

(defn- compile-source [relative]
  (let [path (.getCanonicalPath (io/file relative))
        text (slurp path :encoding "UTF-8")
        emitter (:emitter (b/c-backend-stage2-plan-emitter-source-rule! path :jvm))]
    (b/p15-s23-stage2-compiler-artifact-plan emitter path text)))

(def ^:private context {:engine :stage2-plan-compiler-test})

(defn- capture-outcome [f]
  (let [out (java.io.StringWriter.)
        res (binding [*out* out]
              (try
                {:status :ok :value (f)}
                (catch clojure.lang.ExceptionInfo ex
                  {:status :diagnostic
                   :id (:id (ex-data ex))
                   :message (ex-message ex)
                   :data (dissoc (ex-data ex) :cause-message)})
                (catch Throwable t
                  {:status :throwable
                   :class (.getName (class t))
                   :message (.getMessage t)})))]
    (assoc res :stdout (str out))))

(defn- assert-parity [plan fn-name args]
  (let [compiled (binding [compiler/*enabled* true]
                   (capture-outcome #(b/p15-s23-stage2-runtime-execute-function context plan fn-name args)))
        interpreted (binding [compiler/*enabled* false]
                      (capture-outcome #(b/p15-s23-stage2-runtime-execute-function context plan fn-name args)))]
    (is (= interpreted compiled)
        (str "Mismatch between compiled and interpreted execution for " fn-name " " args))
    compiled))

(deftest compiled-execution-matches-interpreter-across-runtime-fixtures
  (doseq [path ["bootstrap/clojure/fixtures/runtime-arithmetic/accepted.uform"
                "bootstrap/clojure/fixtures/runtime-arithmetic/rejected.uform"
                "bootstrap/clojure/fixtures/runtime-comparisons/accepted.uform"
                "bootstrap/clojure/fixtures/runtime-comparisons/rejected.uform"
                "bootstrap/clojure/fixtures/runtime-values/accepted.uform"
                "bootstrap/clojure/fixtures/runtime-values/rejected.uform"
                "bootstrap/clojure/fixtures/runtime-control/accepted.uform"
                "bootstrap/clojure/fixtures/runtime-control/rejected.uform"
                "examples/hello.uform"
                "examples/core-app.uform"]]
    (testing path
      (let [plan (compile-source path)]
        (doseq [[fn-name definition] (:functions plan)
                :when (empty? (:params definition))]
          (assert-parity plan fn-name []))))))

(deftest tail-recursion-mutual-recursion-and-shadowing-parity
  (let [plan
        {:kind :uniform/stage2-compiler-artifact-plan
         :compiler-artifact-plan? true
         :source {:path "synthetic-parity.uform"}
         :module {:module 'synthetic.parity :profile :hosted :target :jvm :effects #{} :capabilities #{}}
         :functions
         {'fn-sum
          {:params ['n 'acc]
           :instructions
           [{:op :if
             :test {:op :builtin-call :function '= :args [{:op :local :name 'n} {:op :literal :value 0}]}
             :then {:op :local :name 'acc}
             :else {:op :recur
                    :args [{:op :builtin-call :function '- :args [{:op :local :name 'n} {:op :literal :value 1}]}
                           {:op :builtin-call :function '+ :args [{:op :local :name 'acc} {:op :local :name 'n}]}]}}]}
          'loop-sum
          {:params ['n]
           :instructions
           [{:op :let
             :bindings [{:name 'acc :expr {:op :literal :value 100}}]
             :body [{:op :loop
                     :bindings [{:name 'i :expr {:op :local :name 'n}}
                                {:name 'acc :expr {:op :local :name 'acc}}]
                     :body [{:op :if
                             :test {:op :builtin-call :function '= :args [{:op :local :name 'i} {:op :literal :value 0}]}
                             :then {:op :local :name 'acc}
                             :else {:op :recur
                                    :args [{:op :builtin-call :function '- :args [{:op :local :name 'i} {:op :literal :value 1}]}
                                           {:op :builtin-call :function '+ :args [{:op :local :name 'acc} {:op :local :name 'i}]}]}}]}]}]}
          'mutual-even?
          {:params ['n]
           :instructions
           [{:op :if
             :test {:op :builtin-call :function '= :args [{:op :local :name 'n} {:op :literal :value 0}]}
             :then {:op :literal :value true}
             :else {:op :function-call :function 'mutual-odd?
                    :args [{:op :builtin-call :function '- :args [{:op :local :name 'n} {:op :literal :value 1}]}]}}]}
          'mutual-odd?
          {:params ['n]
           :instructions
           [{:op :if
             :test {:op :builtin-call :function '= :args [{:op :local :name 'n} {:op :literal :value 0}]}
             :then {:op :literal :value false}
             :else {:op :function-call :function 'mutual-even?
                    :args [{:op :builtin-call :function '- :args [{:op :local :name 'n} {:op :literal :value 1}]}]}}]}
          'shadow-specials
          {:params ['if 'let]
           :instructions
           [{:op :let
             :bindings [{:name 'recur :expr {:op :local :name 'if}}
                        {:name 'str :expr {:op :builtin-call :function '+ :args [{:op :local :name 'recur} {:op :local :name 'let}]}}]
             :body [{:op :local :name 'str}]}]}
          'duplicate-map-and-set
          {:params []
           :instructions
           [{:op :vector-literal
             :items [{:op :map-literal
                      :entries [{:key {:op :literal :value :a} :value {:op :literal :value 1}}
                                {:key {:op :literal :value :a} :value {:op :literal :value 2}}
                                {:key {:op :literal :value :b} :value {:op :literal :value 3}}]}
                     {:op :set-literal
                      :items [{:op :literal :value :x} {:op :literal :value :x} {:op :literal :value :y}]}]}]}}}]
    (is (= {:status :ok :value 1250025000 :stdout ""}
           (assert-parity plan 'fn-sum [50000 0])))
    (is (= {:status :ok :value 1250025100 :stdout ""}
           (assert-parity plan 'loop-sum [50000])))
    (is (= {:status :ok :value true :stdout ""}
           (assert-parity plan 'mutual-even? [42])))
    (is (= {:status :ok :value false :stdout ""}
           (assert-parity plan 'mutual-even? [41])))
    (is (= {:status :ok :value 30 :stdout ""}
           (assert-parity plan 'shadow-specials [11 19])))
    (is (= {:status :ok :value [{:a 2 :b 3} #{:x :y}] :stdout ""}
           (assert-parity plan 'duplicate-map-and-set [])))))

(deftest diagnostic-parity-for-runtime-rejections
  (let [plan
        {:kind :uniform/stage2-compiler-artifact-plan
         :compiler-artifact-plan? true
         :source {:path "diag-parity.uform"}
         :module {:module 'diag.parity :profile :hosted :target :jvm :effects #{} :capabilities #{}}
         :functions
         {'good {:params ['x] :instructions [{:op :local :name 'x}]}
          'missing-local {:params [] :instructions [{:op :local :name 'nope}]}
          'nontail-recur {:params ['x]
                          :instructions [{:op :vector-literal :items [{:op :recur :args [{:op :local :name 'x}]}]}]}
          'wrong-recur-arity {:params ['x]
                              :instructions [{:op :recur :args [{:op :local :name 'x} {:op :literal :value 1}]}]}
          'malformed-throw {:params []
                            :instructions [{:op :throw :value {:op :literal :value "x"} :extra true}]}
          'source-throw {:params []
                         :instructions [{:op :throw :value {:op :literal :value {:reason :boom}}}]}
          'unknown-call {:params []
                         :instructions [{:op :function-call :function 'missing-fn :args []}]}
          'wrong-fn-arity {:params []
                           :instructions [{:op :function-call :function 'good
                                           :args [{:op :literal :value 1} {:op :literal :value 2}]}]}
          'wrong-builtin-arity {:params []
                                :instructions [{:op :builtin-call :function 'quot :args [{:op :literal :value 10}]}]}
          'builtin-error {:params []
                          :instructions [{:op :builtin-call :function 'quot :args [{:op :literal :value 10} {:op :literal :value 0}]}]}
          'println-without-effect {:params []
                                   :instructions [{:op :println :args [{:op :literal :value "hi"}]}]}}}]
    (is (= "L2-UNKNOWN-CORE-FORM" (:id (assert-parity plan 'missing-fn []))))
    (is (= "L2-FUNCTION-ARITY" (:id (assert-parity plan 'good []))))
    (is (= "L2-UNKNOWN-SYMBOL" (:id (assert-parity plan 'missing-local []))))
    (is (= "L2-RECUR-TARGET" (:id (assert-parity plan 'nontail-recur [1]))))
    (is (= "L2-RECUR-TARGET" (:id (assert-parity plan 'wrong-recur-arity [1]))))
    (is (= "L2-THROW-ILLEGAL" (:id (assert-parity plan 'malformed-throw []))))
    (assert-parity plan 'source-throw [])
    (is (= "L2-UNKNOWN-CORE-FORM" (:id (assert-parity plan 'unknown-call []))))
    (is (= "L2-FUNCTION-ARITY" (:id (assert-parity plan 'wrong-fn-arity []))))
    (is (= "L2-BUILTIN-ARITY" (:id (assert-parity plan 'wrong-builtin-arity []))))
    (is (= "L2-BUILTIN-ERROR" (:id (assert-parity plan 'builtin-error []))))
    (assert-parity plan 'println-without-effect [])))

(deftest redef-fallback-and-catalog-parity
  (compiler/reset-stats!)
  (let [catalog-plan (compile-source "bootstrap/clojure/fixtures/self-hosting/sh-25/component_build_engine.uform")
        compiled (binding [compiler/*enabled* true]
                   (b/p15-s23-stage2-runtime-execute-function context catalog-plan 'sh25-authoritative-component-catalog []))
        interpreted (binding [compiler/*enabled* false]
                      (b/p15-s23-stage2-runtime-execute-function context catalog-plan 'sh25-authoritative-component-catalog []))]
    (is (vector? compiled))
    (is (= interpreted compiled))
    (is (pos? (:compiled (compiler/stats))))
    (is (zero? (:eval-fallback (compiler/stats)))))
  (let [plan {:kind :uniform/stage2-compiler-artifact-plan
              :compiler-artifact-plan? true
              :source {:path "redef.uform"}
              :module {:module 'redef.parity :profile :hosted :target :jvm :effects #{} :capabilities #{}}
              :functions {'f {:params [] :instructions [{:op :builtin-call :function '+
                                                         :args [{:op :literal :value 1} {:op :literal :value 2}]}]}}}
        seen (atom nil)]
    (with-redefs [runtime/hosted-add (fn [args] (reset! seen args) 999)]
      (is (= 999 (b/p15-s23-stage2-runtime-execute-function context plan 'f [])))
      (is (= [1 2] @seen)))))

(deftest fast-canonical-value-and-hash-match-legacy-pr-str
  (letfn [(legacy-canon [v]
            (cond
              (map? v) [:map (->> (mapv (fn [[k item]]
                                          (let [e [(legacy-canon k) (legacy-canon item)]]
                                            [(pr-str e) e]))
                                        v)
                                  (sort-by first)
                                  (mapv second))]
              (set? v) [:set (->> (mapv (fn [item]
                                          (let [e (legacy-canon item)]
                                            [(pr-str e) e]))
                                        v)
                                  (sort-by first)
                                  (mapv second))]
              (vector? v) [:vector (mapv legacy-canon v)]
              (seq? v) [:list (mapv legacy-canon v)]
              :else v))
          (legacy-hash [v]
            (str "sha256:"
                 (digest/sha256-hex
                  (binding [*print-length* nil *print-level* nil *print-meta* true]
                    (pr-str (legacy-canon v))))))]
    (doseq [sample [{:b "two\nlines\t\"quoted\"\\backslash\f\b" :a 42 :nil-k nil :bools [true false]}
                    {"a" 1 "a " 2 "a b" 3 :kw {:nested 'sym} (with-meta 'meta-sym {:m 1}) [1 2N 3/4 1.5M]}
                    #{{:x 1} {:x 2} "set-str" :k 'sym (list 1 2 3)}
                    (with-meta ['vec-with-meta] {:origin :test})]]
      (is (= (legacy-canon sample) (b/reader-canonical-value sample)))
      (is (= (legacy-hash sample) (b/reader-canonical-hash sample)))
      (is (= (legacy-hash sample)
             (letfn [(norm [x] (canonical/reader-canonical-value norm x))]
               (canonical/reader-canonical-hash digest/sha256-hex norm sample)))))))
