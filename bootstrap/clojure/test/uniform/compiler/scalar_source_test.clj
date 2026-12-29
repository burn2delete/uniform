(ns uniform.compiler.scalar-source-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.bootstrap]
            [uniform.compiler.scalar-source :as scalar-source]
            [uniform.digest :as digest])
  (:import [java.nio.charset StandardCharsets]))

(def ^:private source-path "src/convergence/scalar.uform")
(def ^:private header
  (str "(ns convergence.scalar\n"
       "  (:profile :core)\n"
       "  (:targets #{:js-ts :silicon-i64})\n"
       "  (:effects #{})\n"
       "  (:capabilities #{})\n"
       "  (:safety :safe)\n"
       "  (:exports [choose]))\n\n"))

(defn- stage0 [text]
  ((var-get (ns-resolve 'uniform.bootstrap 'application-stage0-syntax))
   source-path text))

(defn- facts [text]
  (let [{:keys [forms records]} (stage0 text)]
    (scalar-source/facts source-path text forms records)))

(defn- make-source [body]
  (str header "(defn choose [^Bool flag ^I64 left ^I64 right]\n  " body ")\n"))

(defn- source-slice [text [start end]]
  (let [source (.getBytes ^String text StandardCharsets/UTF_8)]
    (String. source (int start) (int (- end start)) StandardCharsets/UTF_8)))

(defn- ast-nodes [node]
  (case (:tag node)
    :if (into [node] (mapcat ast-nodes [(:test node) (:then node) (:else node)]))
    :let (into [node]
               (concat (mapcat (comp ast-nodes :init) (:bindings node))
                       (ast-nodes (:body node))))
    [node]))

(deftest anchor-source-facts-use-u01-byte-occurrences
  (let [text (str header
                  "(defn choose [^Bool flag ^I64 left ^I64 right]\n"
                  "  (let [chosen (if flag left right)]\n"
                  "    chosen))\n")
        result (facts text)]
    (is (= (str "sha256:" (digest/sha256-hex text)) (:digest result)))
    (is (= [148 154] (:export-span result)))
    (is (= [159 255] (:function-span result)))
    (is (= [{:name "flag" :type "Bool" :span [179 183]}
            {:name "left" :type "I64" :span [189 193]}
            {:name "right" :type "I64" :span [199 204]}]
           (:parameters result)))
    (is (= {:tag :let :type "I64" :span [208 254]
            :bindings
            [{:name "chosen" :type "I64" :span [214 220]
              :init {:tag :if :type "I64" :span [221 241]
                     :test {:tag :local :type "Bool" :span [225 229]
                            :name "flag" :ordinal 0}
                     :then {:tag :local :type "I64" :span [230 234]
                            :name "left" :ordinal 1}
                     :else {:tag :local :type "I64" :span [235 240]
                            :name "right" :ordinal 2}}}]
            :body {:tag :local :type "I64" :span [247 253]
                   :name "chosen" :ordinal 3}}
           (:body result)))
    (is (= "choose" (source-slice text (:export-span result))))
    (let [function-text (source-slice text (:function-span result))
          prefix "(defn choose [^Bool flag ^I64 left ^I64 right]\n"]
      (is (= prefix (subs function-text 0 (count prefix)))))
    (doseq [node (ast-nodes (:body result))]
      (is (pos? (second (:span node))))
      (is (<= (first (:span node)) (second (:span node)))))))

(deftest every-adopted-s02-shape-has-source-facts
  ;; These portable source specimens mirror all 15 adopted example shapes
  ;; without relying on external filesystem fixtures.
  (let [cases
        [["choose" "(let [chosen (if flag left right)] chosen)" :let]
         ["whitespace" "(let [chosen (if flag left right)]\n\n    chosen)" :let]
         ["policy-order" "(let [chosen (if flag left right)] chosen)" :let]
         ["rename" "(let [winner (if flag left right)] winner)" :let]
         ["swapped" "(let [chosen (if flag right left)] chosen)" :let]
         ["minimum" "-9223372036854775808" :literal]
         ["maximum" "9223372036854775807" :literal]
         ["lexical" "(let [x 9007199254740993] x)" :let]
         ["conditional" "(if false 7 9)" :if]
         ["empty-let" "(let [] left)" :let]
         ["sequential" "(let [first left second (if flag first right)] second)" :let]
         ["shadow" "(let [left left left (if flag left right)] left)" :let]
         ["nested" "(if flag (if flag left right) right)" :if]
         ["bool" "(if (if flag true false) left right)" :if]
         ["cascade" "(let [x (let [inner -1] inner) flag (if flag false true)] (if flag x -1))" :let]]]
    (doseq [[case-name body expected-tag] cases]
      (testing case-name
        (let [text (make-source body)
              result (facts text)
              nodes (ast-nodes (:body result))]
          (is (= expected-tag (get-in result [:body :tag])))
          (is (= 3 (count (:parameters result))))
          (is (= "choose" (source-slice text (:export-span result))))
          (is (string? (:digest result)))
          (is (seq nodes))
          (doseq [node nodes]
            (let [[start end] (:span node)]
              (is (<= 0 start end (alength (.getBytes text "UTF-8")))))))))))

(deftest parameter-and-expression-spans-count-utf8-bytes
  (let [text (str ";; λ🙂\n"
                  "(ns convergence.scalar (:profile :core)"
                  " (:targets #{:js-ts :silicon-i64})"
                  " (:effects #{}) (:capabilities #{}) (:safety :safe)"
                  " (:exports [choose]))\n"
                  "(defn choose [^Bool ; μ annotation\n flag ^I64 α ^I64 right]"
                  " (let [x α] (if flag x right)))")
        result (facts text)
        alpha (second (:parameters result))
        alpha-reference (get-in result [:body :bindings 0 :init])
        utf8 (alength (.getBytes "α" StandardCharsets/UTF_8))]
    (is (= "α" (:name alpha)))
    (is (= "α" (source-slice text (:span alpha))))
    (is (= utf8 (- (second (:span alpha)) (first (:span alpha)))))
    (is (= "α" (source-slice text (:span alpha-reference))))
    (is (not= (:span alpha) (:span alpha-reference)))
    (is (= (str "sha256:" (digest/sha256-hex text)) (:digest result)))
    (is (not= (count text) (alength (.getBytes text StandardCharsets/UTF_8))))))

(deftest exact-i64-values-shadowing-and-preorder-ordinals
  (let [minimum-text (make-source "-9223372036854775808")
        maximum-text (make-source "9223372036854775807")
        minimum (get-in (facts minimum-text) [:body :value])
        maximum (get-in (facts maximum-text) [:body :value])
        shadow-text (make-source "(let [flag flag] (let [x left y x] (if flag y right)))")
        shadow (facts shadow-text)
        root-let (:body shadow)
        nested-let (:body root-let)
        if-node (:body nested-let)]
    (is (= -9223372036854775808N minimum))
    (is (= 9223372036854775807N maximum))
    ;; The first initializer resolves the parameter before the new flag is
    ;; activated. Nested binders reserve IDs in preorder: b3, b4, b5.
    (is (= 0 (get-in root-let [:bindings 0 :init :ordinal])))
    (is (= 3 (get-in if-node [:test :ordinal])))
    (is (= 5 (get-in if-node [:then :ordinal])))
    (is (= 2 (get-in if-node [:else :ordinal])))))

(deftest rejects-unsupported-or-unresolved-source-forms
  (doseq [body ["(+ left right)" "missing" "(if 1 left right)" "flag"]]
    (is (thrown? clojure.lang.ExceptionInfo (facts (make-source body))))))
