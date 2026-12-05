; Semantic decomposition of committed HEAD reader line 154235.
; Loaded into uniform.bootstrap; intentionally no ns form.

(clojure.core/defn
 semantic-late-sh07-core-resolution-projection!-fn
 [walk
  projected-syntax-id
  remember-scope!
  consume-scope!
  add-reference!
  scope-by-syntax-id
  declaration-syntax-by-upstream-id
  source-path
  syntax
  value
  items
  operator
  path
  scope-chain
  position]
 (let
  [named?
   (symbol? (second items))
   parameter-index
   (if named? 2 1)
   parameters
   (get items parameter-index [])
   param-slot-path
   (conj path parameter-index)
   type-annotations
   (get-in syntax [:sh07/source-occurrences :type-annotations])
   meta-type
   (fn [v] (when-let [m (meta v)] (or (:type m) (:tag m))))
   ret-type
   (or (get type-annotations param-slot-path)
       (meta-type parameters))
   params-path
   (if (some? ret-type) (conj param-slot-path 1) param-slot-path)
   binding-paths
   (cond->
    (sh07-core-parameter-binding-paths parameters params-path type-annotations)
    named?
    (conj {:name (with-meta (second items) nil), :path (conj path 1)}))
   scope
   (consume-scope! syntax (first scope-chain) binding-paths)
   nested
   (cons (:scope-id scope) scope-chain)
   walk-type!
   (fn [type type-path]
     (if (symbol? type)
       (walk syntax (with-meta type nil) type-path nested :type)
       (when (and (seq? type) (= 2 (count type)) (every? symbol? type))
         (remember-scope! syntax type-path type nested)
         (doseq [[child item] (map-indexed vector type)]
           (walk syntax (with-meta item nil) (conj type-path child) nested :type)))))]
  (swap!
   scope-by-syntax-id
   assoc
   (projected-syntax-id syntax path value)
   (:sh07/projected-scope-id scope))
  (add-reference! syntax (conj path 0) 'fn :operator scope-chain)
  (when (some? ret-type)
    (remember-scope! syntax param-slot-path :uniform.checked-core/metadata-wrapper nested)
    (walk-type! ret-type (conj param-slot-path 0)))
  (remember-scope! syntax params-path parameters nested)
  (doseq
   [[binding projected] (map vector (:bindings scope) binding-paths)]
   (let
    [syntax-id (projected-syntax-id syntax (:path projected) (:name projected))]
    (swap! scope-by-syntax-id assoc syntax-id (:sh07/projected-scope-id scope))
    (swap! declaration-syntax-by-upstream-id assoc (:binding-syntax-id binding) syntax-id)))
  (dotimes [index (count parameters)]
    (let [param (get parameters index)
          wrapper-path (conj params-path index)
          ptype (or (get type-annotations wrapper-path) (meta-type param))]
      (when (some? ptype)
        (remember-scope! syntax wrapper-path :uniform.checked-core/metadata-wrapper nested)
        (walk-type! ptype (conj wrapper-path 0))
        (remember-scope! syntax (conj wrapper-path 1) (with-meta param nil) nested))))
  (doseq [index (range (inc parameter-index) (count items))]
    (walk syntax (get items index) (conj path index) nested :expression))))
