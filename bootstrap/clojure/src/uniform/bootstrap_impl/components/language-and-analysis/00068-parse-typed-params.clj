

(defn parse-typed-params
  [params]
  (loop [items (seq params)
         parsed []]
    (cond
      (nil? items) parsed

      (= '& (first items))
      (let [rest-name (second items)]
        (when-not (symbol? rest-name)
          (fail! "L5-ANNOTATION-REQUIRED"
                 "rest parameter requires a symbolic name"
                 {:params params
                  :remediation "Use a symbol after & in parameter vectors."}))
        (recur (nnext items)
               (conj parsed {:name (with-meta rest-name nil) :type "Dynamic" :rest? true})))

      (symbol? (first items))
      (let [sym (first items)
            clean-name (with-meta sym nil)
            annotated-type (when-let [m (meta sym)] (or (:type m) (:tag m)))]
        (if (some? annotated-type)
          (recur (next items)
                 (conj parsed {:name clean-name :type (type-form-name annotated-type) :declared? true}))
          (recur (next items)
                 (conj parsed {:name clean-name :type "Dynamic"}))))

      :else
      (fail! "L5-ANNOTATION-REQUIRED"
             "function parameter requires a symbol and optional ^Type annotation"
             {:params params
              :remediation "Use parameters such as [value] or [^String value]."}))))