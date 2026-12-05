(ns uniform.macro-expansion.builtins
  (:require [uniform.macro-expansion.operations :as operations]))

(defn- form-type-meta-entry
  [value]
  (when-let [m (meta value)]
    (cond
      (contains? m :type) [true (:type m)]
      (contains? m :tag) [true (:tag m)]
      :else nil)))

(defn defn-output
  [args call-span ops]
  (let [name (first args)
        tail (rest args)
        attrs (when (map? (first tail)) (first tail))
        tail (if attrs (rest tail) tail)]
    (when-not (symbol? name)
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX"
       "defn expansion requires a symbolic name and vector parameters"
       {:source-span call-span
        :form (cons 'defn args)
        :remediation "Use (defn name [args] body...)."}))
    (let [[name-return-present? name-return] (form-type-meta-entry name)
          clean-name (with-meta name nil)]
      (if (vector? (first tail))
        (let [[params & body] tail
              [params-return-present? params-return] (form-type-meta-entry params)]
          (when (and name-return-present? params-return-present?)
            (operations/fail!
             ops "L4-MACRO-NOT-SYNTAX"
             "defn cannot specify return type on both function name and parameter vector"
             {:source-span call-span
              :form (cons 'defn args)
              :remediation "Place the return ^Type on either the function name or the parameter vector."}))
          (let [clean-params (cond-> params
                               (and name-return-present? (not params-return-present?))
                               (vary-meta assoc :type name-return)
                               attrs
                               (vary-meta merge attrs))]
            (list 'def clean-name (cons 'fn (cons clean-params body)))))
        (let [clauses (seq tail)]
          (when-not (and clauses (every? #(and (seq? %) (vector? (first %))) clauses))
            (operations/fail!
             ops "L4-MACRO-NOT-SYNTAX"
             "defn expansion requires a symbolic name and vector parameters"
             {:source-span call-span
              :form (cons 'defn args)
              :remediation "Use (defn name [args] body...) or (defn name ([args] body...) ...)."}))
          (when name-return-present?
            (operations/fail!
             ops "L4-MACRO-NOT-SYNTAX"
             "multi-arity defn must place return types on each arity parameter vector"
             {:source-span call-span
              :form (cons 'defn args)
              :remediation "Use (^Ret [args] body...) on each arity clause."}))
          (list 'def clean-name (cons 'fn clauses)))))))

(defn when-output
  [args call-span ops]
  (let [[condition & body] args]
    (when (nil? condition)
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX" "when requires a condition"
       {:source-span call-span
        :remediation "Use (when condition body...)."}))
    (list 'if condition (cons 'do body) nil)))

(defn thread-first-step
  [value step]
  (if (seq? step)
    (apply list (first step) value (rest step))
    (list step value)))

(defn thread-first-output
  [args call-span ops]
  (let [[initial & steps] args
        thread-step (operations/operation ops :thread-first-step
                                          thread-first-step)]
    (when (nil? initial)
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX"
       "thread-first requires an initial expression"
       {:source-span call-span
        :remediation "Use (-> value step...)."}))
    (reduce thread-step initial steps)))

(defn registry
  [builtin-macros ops]
  (let [macros (or (:builtin-macros ops) builtin-macros)]
    (reduce-kv (fn [acc name macro]
                 (assoc acc name macro (:identity macro) macro))
               {}
               macros)))
