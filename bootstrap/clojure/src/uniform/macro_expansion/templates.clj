(ns uniform.macro-expansion.templates
  (:require [uniform.macro-expansion.collection :as collection]
            [uniform.macro-expansion.operations :as operations]))

(defn parse-param-list
  [params ops]
  (loop [items (seq params)
         fixed []]
    (cond
      (nil? items) {:fixed fixed :rest nil}
      (= '& (first items))
      (let [rest-name (second items)]
        (when-not (and (symbol? rest-name) (nil? (nnext items)))
          (operations/fail!
           ops "L4-MACRO-NOT-SYNTAX"
           "macro rest parameter must be a single symbol"
           {:params params
            :remediation "Use a parameter vector such as [x & body]."}))
        {:fixed fixed :rest rest-name})
      (symbol? (first items)) (recur (next items) (conj fixed (first items)))
      :else
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX" "macro parameters must be symbols"
       {:params params :remediation "Use symbolic macro parameters."}))))

(defn bind-macro-arguments
  [macro args call-span ops]
  (let [{:keys [fixed rest]} (:params macro)]
    (when (or (< (count args) (count fixed))
              (and (nil? rest) (not= (count args) (count fixed))))
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX"
       "macro call does not match the accepted syntax shape"
       {:source-span call-span
        :macro (:identity macro)
        :params fixed
        :rest rest
        :argument-count (count args)
        :remediation
        "Call the macro with the syntax shape declared by its parameter vector."}))
    (let [fixed-bindings (zipmap fixed (take (count fixed) args))
          bindings (if rest
                     (assoc fixed-bindings rest (vec (drop (count fixed) args)))
                     fixed-bindings)
          argument-occurrences (get (meta args) collection/macro-argument-occurrences-key)
          occurrence-bindings
          (when argument-occurrences
            (cond-> (zipmap fixed (take (count fixed) argument-occurrences))
              rest (assoc rest (vec (drop (count fixed) argument-occurrences)))))]
      (if occurrence-bindings
        (with-meta bindings
          (assoc (or (meta bindings) {}) collection/macro-argument-occurrences-key
                 occurrence-bindings))
        bindings))))

(declare expand-template)

(defn expand-template-items
  [env items ops]
  (let [splice-key (or (:splice-key ops) :uniform.macro-expansion/splice)
        expand (or (:expand-template ops)
                   (fn [inner-env template]
                     (expand-template inner-env template ops)))]
    (mapcat (fn [item]
              (let [expanded (expand env item)]
                (if (and (map? expanded) (contains? expanded splice-key))
                  (get expanded splice-key)
                  [expanded])))
            items)))

(defn macro-env-value
  [env sym ops]
  (if (contains? env sym)
    (get env sym)
    (operations/fail!
     ops "L4-MACRO-NOT-SYNTAX"
     "syntax template references an unbound macro parameter"
     {:symbol sym
      :remediation
      "Use only symbols bound by the macro parameter vector inside unquote forms."})))

(defn- placeholder-parameter [form]
  (when (and (seq? form) (= 2 (count form))
             (#{'unquote 'splice-unquote} (first form))
             (symbol? (second form)))
    [(first form) (second form)]))

(defn- occurrence-origins [edge]
  (or (seq (:origins edge))
      (when-let [origin (:origin edge)] [origin])
      []))

(defn expand-template
  [env template ops]
  (let [splice-key (or (:splice-key ops) :uniform.macro-expansion/splice)
        expand (or (:expand-template ops)
                   (fn [inner-env value] (expand-template inner-env value ops)))
        env-value (or (:macro-env-value ops)
                      (fn [inner-env sym] (macro-env-value inner-env sym ops)))
        param-occurrences (get (meta env) collection/macro-argument-occurrences-key)
        expand-edges
        (fn [form kind]
          (let [source-edges (collection/children form nil nil nil
                                                  (fn [id message data]
                                                    (operations/fail! ops id message data)))
                expanded-edges
                (mapcat
                 (fn [edge]
                   (let [[placeholder parameter] (placeholder-parameter (:value edge))
                         parameter-occurrence (get param-occurrences parameter)
                         expanded (expand env (:value edge))
                         spliced? (and (map? expanded) (contains? expanded splice-key))
                         values (if spliced? (get expanded splice-key) [expanded])
                         origins (occurrence-origins edge)]
                     (map-indexed
                      (fn [value-index value]
                        (let [source-edge (when parameter
                                            (if (= placeholder 'splice-unquote)
                                              (when (vector? parameter-occurrence)
                                                (get parameter-occurrence value-index))
                                              parameter-occurrence))
                              source-origins (occurrence-origins source-edge)
                              substitution-origin
                              (when source-edge
                                {:form-id (or (:child-form-id source-edge) (:form-id source-edge))
                                 :span (:span source-edge) :origin (:origin source-edge)
                                 :origins source-origins})]
                          (cond-> (assoc edge :value value
                                         :template-form-id (:form-id edge)
                                         :template-span (:span edge)
                                         :template-origin (:origin edge))
                            source-edge
                            (assoc :source-form-id
                                   (or (:source-form-id source-edge) (:form-id source-edge))
                                   :substitution-form-id
                                   (or (:child-form-id source-edge) (:form-id source-edge))
                                   :substitution-span (:span source-edge)
                                   :substitution-origin substitution-origin
                                   :origins (vec (concat origins source-origins))))))
                      values)))
                 source-edges)
                role-for (fn [ordinal]
                           (case kind
                             :list (if (zero? ordinal) :operator :operand)
                             :map (if (even? ordinal) :map-key :map-value)
                             :set :set-item :vector :vector-item :operand))]
            (mapv (fn [ordinal edge]
                    (assoc edge :ordinal ordinal :occurrence-id [nil ordinal]
                           :role (role-for ordinal)))
                  (range) expanded-edges)))]
    (cond
      (seq? template)
      (case (first template)
        unquote
        (let [[_ sym] template]
          (when-not (symbol? sym)
            (operations/fail! ops "L4-MACRO-NOT-SYNTAX"
                              "unquote requires a macro parameter symbol"
                              {:form template}))
          (env-value env sym))
        splice-unquote
        (let [[_ sym] template value (env-value env sym)]
          (when-not (sequential? value)
            (operations/fail! ops "L4-MACRO-NOT-SYNTAX"
                              "splice-unquote requires a rest parameter value"
                              {:form template :value value}))
          {splice-key value})
        (collection/materialize :list (expand-edges template :list)))

      (vector? template)
      (collection/materialize :vector (expand-edges template :vector))

      (map? template)
      (collection/materialize :map (expand-edges template :map))

      (set? template)
      (collection/materialize :set (expand-edges template :set))
      :else template)))

(defn- fixed-parameter? [macro value]
  (and (symbol? value) (some #{value} (get-in macro [:params :fixed]))))

(defn- unquote-form [parameter]
  (list 'unquote parameter))

(defn- normalize-collection-constructor [macro form ops]
  (let [kind (cond (map? form) :map (set? form) :set)
        fail (fn [id message data] (operations/fail! ops id message data))
        edges (collection/children form nil nil nil fail)]
    (when (and (= kind :map) (odd? (count edges)))
      (operations/fail! ops "C2-MAP" "Map syntax constructor has odd arity"
                        {:macro (:identity macro) :form form :occurrence-count (count edges)}))
    (when (or (= kind :set) (and (= kind :map) (even? (count edges))))
      (let [normalized
            (mapv (fn [ordinal edge]
                    (let [value (:value edge)
                          valid? (if (= kind :map)
                                   (if (even? ordinal)
                                     (collection/inert-e0-literal? value)
                                     (or (collection/inert-e0-literal? value)
                                         (fixed-parameter? macro value)))
                                   (or (collection/inert-e0-literal? value)
                                       (fixed-parameter? macro value)))]
                      (when-not valid?
                        (operations/fail!
                         ops "L4-MACRO-NOT-SYNTAX"
                         "collection syntax constructor permits only fixed parameters and inert E0 literals"
                         {:macro (:identity macro) :form form :ordinal ordinal
                          :value value :constructor-kind kind}))
                      (if (fixed-parameter? macro value)
                        (assoc edge :value (unquote-form value))
                        edge)))
                  (range) edges)]
        (collection/materialize kind normalized)))))

(defn parse-syntax-template
  [macro call-span ops]
  (let [body (:body macro)
        form (when (= 1 (count body)) (first body))
        syntax-quote? (and (seq? form) (= 'syntax-quote (first form)))]
    (cond
      syntax-quote?
      (second form)

      (fixed-parameter? macro form)
      (unquote-form form)

      (and (or (map? form) (set? form)))
      (normalize-collection-constructor macro form ops)

      :else
      (operations/fail!
       ops "L4-MACRO-NOT-SYNTAX"
       "stage0 macros must return syntax through a syntax-quote template, fixed parameter, or restricted ordered collection constructor"
       {:source-span call-span
        :macro (:identity macro)
        :body body
        :remediation
        "Return syntax-quote output, a fixed parameter, or an ordered Map/Set of fixed syntax parameters and inert unqualified keywords."}))))
