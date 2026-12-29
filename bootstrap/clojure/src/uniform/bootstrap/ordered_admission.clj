(ns uniform.bootstrap.ordered-admission
  "Pre-effect resolution for the hosted seed. Walk the expanded syntax,
  without evaluating it or constructing instructions."
  (:require [uniform.diagnostics :refer [fail!]]
            [uniform.reader :as reader]))

(defn- refuse! [module id message data]
  (fail! id message
         (merge {:source-span {:source (:source-path module)}
                 :remediation "Use the supported stage0 forms with closed lexical references."}
                data)))

(defn- arity! [module op args expected]
  (refuse! module "L2-BUILTIN-ARITY" "stage0 builtin call has the wrong arity"
           {:function op :expected-arity expected :actual-arity (count args)}))

(defn- check-call! [module builtins op args]
  (let [n (count args)]
    (cond
      (contains? builtins op)
      (case op
        (- / = conj) (when (< n 1) (arity! module op args "at least 1"))
        (< > <= >=) (when (< n 2) (arity! module op args "at least 2"))
        (first second rest count build-read-declared-input)
        (when-not (= n 1) (arity! module op args 1))
        get (when-not (<= 2 n 3) (arity! module op args "2 to 3"))
        hash-map (when (odd? n) (arity! module op args "an even number of arguments"))
        assoc (cond (< n 3) (arity! module op args "at least 3")
                    (even? n) (arity! module op args "a collection followed by key/value pairs"))
        nil)
      (contains? (:function-table module) op)
      (let [arity (count (get-in module [:function-table op :params]))]
        (when-not (= n arity)
          (refuse! module "L2-FUNCTION-ARITY" "stage0 function call has the wrong arity"
                   {:function op :expected-arity arity :actual-arity n})))
      :else
      (refuse! module "L2-UNKNOWN-CORE-FORM" "stage0 cannot execute this form"
               {:operator op}))))

(declare check-expr!)

(defn- check-let! [module builtins locals [bindings & body]]
  (when-not (and (vector? bindings) (even? (count bindings)))
    (refuse! module "L2-LET-BINDING" "let requires an even binding vector"
             {:bindings bindings}))
  (let [scope (reduce (fn [env [name expr]]
                        (when-not (symbol? name)
                          (refuse! module "L2-LET-BINDING" "let binding name must be a symbol"
                                   {:binding name}))
                        (check-expr! module builtins env expr)
                        (conj env name))
                      locals (partition 2 bindings))]
    (doseq [form body] (check-expr! module builtins scope form))))

(defn- check-expr! [module builtins locals form]
  (let [visit #(check-expr! module builtins locals %)]
    (cond
      (symbol? form)
      (when-not (contains? locals form)
        (refuse! module "L2-UNKNOWN-SYMBOL" "stage0 cannot resolve symbol" {:symbol form}))

      (seq? form)
      (let [[op & args] form]
        (case op
          quote (when-not (= 1 (count args)) (arity! module op args 1))
          if (do (when-not (<= 2 (count args) 3) (arity! module op args "2 to 3"))
                 (doseq [arg args] (visit arg)))
          (do println) (doseq [arg args] (visit arg))
          let (check-let! module builtins locals args)
          host-reflect
          (refuse! module "P4-HOST-REFLECTION"
                   "host reflection is not implemented in stage0" {})
          (do (check-call! module builtins op args)
              (doseq [arg args] (visit arg)))))

      (coll? form)
      (if-let [edges (reader/ordered-occurrences form)]
        (doseq [edge edges] (visit (:value edge)))
        (refuse! module "C16-STALE" "stage0 collection requires ordered syntax" {})))))

(defn check! [module builtins]
  (doseq [[_ {:keys [params body]}] (sort-by key (:function-table module))
          expression body]
    (check-expr! module builtins (set params) expression))
  module)
