(ns uniform.self-hosting.sh08-normal-return-inference-kernel-test
  "L2/L5/C7 ordered evaluation retains unresolved normal-completion facts."
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.self-hosting.sh08-function-call-kernel-support :as support]))

(defn- normal-return [form children nominal]
  (support/invoke-c7 'sh08-ft-normal-return-type [form children nominal]))

(deftest ordered-evaluation-defers-a-normal-result-with-an-unresolved-child
  ;; A later pass may establish that the child transfers. Inferring the last
  ;; value now can freeze an invalid branch join into a function return type.
  (doseq [form [:do :let :call :loop]
          missing [nil :uniform.type/unknown]
          children [[missing :uniform.type/string]
                    [:uniform.type/keyword missing :uniform.type/string]]]
    (testing (pr-str [form children])
      (is (= :uniform.type/unknown
             (normal-return form children :uniform.type/string)))))
  (doseq [form [:do :let :call :loop]]
    (is (= :uniform.type/string
           (normal-return form [:uniform.type/keyword :uniform.type/string]
                          :uniform.type/string)))))

(deftest established-nonreturning-evaluation-dominates-unresolved-children
  ;; Keep scanning after unknown: a later transfer still proves that no normal
  ;; result exists. The unresolved child's own type obligation remains separate.
  (doseq [form [:do :let :call :loop]
          children [[:uniform.type/unknown :uniform.type/never]
                    [:uniform.type/never :uniform.type/unknown]
                    [:uniform.type/string :uniform.type/unknown :uniform.type/never]]]
    (is (= :uniform.type/never
           (normal-return form children :uniform.type/string))))
  (doseq [children [[:uniform.type/unknown] [nil :uniform.type/string]]]
    (is (= :uniform.type/never
           (normal-return :throw children :uniform.type/never))))
  (is (= :uniform.type/unknown
         (normal-return :do [:uniform.type/string] :uniform.type/unknown))))

(deftest function-construction-and-branch-rules-retain-their-own-evaluation-policy
  (let [signature {:kind :uniform.type/function}]
    (is (= signature
           (normal-return :fn [:uniform.type/unknown] signature))))
  (is (= :uniform.type/keyword
         (normal-return :if [:uniform.type/bool :uniform.type/never :uniform.type/keyword]
                        :uniform.type/unknown)))
  (is (= :uniform.type/unknown
         (normal-return :if [:uniform.type/bool :uniform.type/unknown :uniform.type/keyword]
                        :uniform.type/keyword)))
  (is (= :uniform.type/never
         (normal-return :if [:uniform.type/never :uniform.type/string :uniform.type/keyword]
                        :uniform.type/unknown)))
  (is (= :uniform.type/keyword
         (normal-return :try [:uniform.type/never :uniform.type/keyword]
                        :uniform.type/unknown)))
  (is (= :uniform.type/unknown
         (normal-return :try [:uniform.type/unknown :uniform.type/keyword]
                        :uniform.type/keyword))))

(deftest ordinary-node-inference-waits-for-evaluated-call-arguments
  (let [call {:node-id :call :core-form :call :children [:operator :argument]}
        edge {:call-core-node-id :call :classification :local-function
              :callee-function-syntax-id :callee}
        signature {:return :uniform.type/string}
        infer (fn [argument]
                (support/invoke-c7 'sh08-ft-infer-node-with-context
                                  [call {:operator signature :argument argument}
                                   {} {:callee signature} [edge] {}]))]
    (is (= :uniform.type/unknown (infer :uniform.type/unknown)))
    (is (= :uniform.type/string (infer :uniform.type/integer)))
    (is (= :uniform.type/never (infer :uniform.type/never)))))
