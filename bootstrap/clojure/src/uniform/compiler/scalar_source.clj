(ns uniform.compiler.scalar-source
  "Source-side facts for the adopted scalar-select.0 fragment.

  This namespace consumes forms from the existing U01 Stage0 reader. It does
  not read source syntax itself and it does not replace C5--C10 checking."
  (:require [uniform.digest :as digest])
  (:import [java.nio.charset StandardCharsets]))

(def ^:private occurrences-key :uniform.reader/ordered-occurrences)
(def ^:private form-id-key :uniform.reader/form-id)
(def ^:private min-i64 -9223372036854775808N)
(def ^:private max-i64 9223372036854775807N)

(defn- reject! [reason facts]
  (throw (ex-info (str "scalar-select source facts: " (name reason))
                  (assoc facts :reason reason))))

(defn- occs [form]
  (let [value (get (meta form) occurrences-key)]
    (if (vector? value)
      value
      (reject! :missing-reader-occurrences
               {:form-id (get (meta form) form-id-key)}))))

(defn- source-bytes ^bytes [^String text]
  (.getBytes text StandardCharsets/UTF_8))

(defn- utf8-size ^long [^String text]
  (alength (source-bytes text)))

(defn- source-slice [^bytes source start end]
  (when-not (and (integer? start) (integer? end)
                 (<= 0 start end (alength source)))
    (reject! :invalid-byte-span {:start start :end end
                                 :source-byte-count (alength source)}))
  (String. source (int start) (int (- end start)) StandardCharsets/UTF_8))

(defn- edge-span [source edge]
  (let [span (:span edge)
        start (:byte-start span)
        end (:byte-end span)
        raw (:raw edge)]
    (when-not (and (string? raw) (= raw (source-slice source start end)))
      (reject! :reader-edge-does-not-match-source
               {:edge-role (:role edge) :raw raw :span [start end]}))
    [start end]))

(defn- root-span [source record]
  (let [span (:span record)
        start (:byte-start span)
        end (:byte-end span)
        raw (:raw record)]
    (when-not (and (string? raw) (= raw (source-slice source start end)))
      (reject! :reader-root-does-not-match-source
               {:form-id (:form-id record) :span [start end]}))
    [start end]))

(defn- child-id [form]
  (get (meta form) form-id-key))

(defn- child-edge [parent child-index]
  (let [edge (nth (occs parent) child-index nil)]
    (when-not edge
      (reject! :missing-reader-child-occurrence
               {:parent-form-id (child-id parent) :child-index child-index}))
    edge))

(defn- exact-form-edges [form role]
  (let [edges (occs form)]
    (when-not (every? #(= role (:role %)) edges)
      (reject! :unexpected-occurrence-role
               {:form-id (child-id form)
                :expected-role role
                :actual-roles (mapv :role edges)}))
    edges))

(defn- name-text [value]
  (when-not (and (symbol? value) (nil? (namespace value)))
    (reject! :expected-unqualified-symbol {:value value}))
  (str value))

(defn- plain-name-span [source edge name]
  (let [[start end] (edge-span source edge)]
    (when-not (= (:raw edge) name)
      (reject! :noncanonical-binder-spelling
               {:name name :raw (:raw edge) :span [start end]}))
    [start end]))

(defn- annotated-name-span
  "The U01 metadata edge owns the full `^Type name` occurrence. Its final
   child is the binder token. Anchor that token at the exact edge end and
   verify both byte slices against the same supplied source snapshot."
  [source edge name]
  (let [[start end] (edge-span source edge)
        size (utf8-size name)
        name-start (- end size)
        source-name (source-slice source name-start end)
        raw-name-start (- (count (:raw edge)) (count name))
        raw-name (when (<= 0 raw-name-start)
                   (subs (:raw edge) raw-name-start))]
    (when-not (and (<= start name-start end)
                   (= name source-name raw-name))
      (reject! :cannot-associate-annotated-binder-token
               {:name name :edge-raw (:raw edge) :edge-span [start end]}))
    [name-start end]))

(defn- type-name [value]
  (let [type (when (or (keyword? value) (symbol? value)) (name value))]
    (if (#{"Bool" "I64"} type)
      type
      (reject! :unsupported-scalar-type {:type value}))))

(defn- parameter-facts [source parameters]
  (when-not (vector? parameters)
    (reject! :expected-parameter-vector {:value parameters}))
  (let [edges (exact-form-edges parameters :vector-item)]
    (when-not (= 3 (count parameters) (count edges))
      (reject! :expected-three-parameters
               {:parameter-count (count parameters) :edge-count (count edges)}))
    (mapv
     (fn [parameter edge expected]
       (let [name (name-text parameter)
             metadata (meta parameter)
             type (type-name (:type metadata))]
         (when-not (= #{:type} (set (keys metadata)))
           (reject! :invalid-parameter-metadata
                    {:name name :metadata-keys (set (keys metadata))}))
         (when-not (= expected type)
           (reject! :parameter-signature-mismatch
                    {:name name :expected expected :actual type}))
         {:name name :type type
          :span (annotated-name-span source edge name)}))
     parameters edges ["Bool" "I64" "I64"])))

(defn- compile-expression [source expression edge environment next-ordinal]
  (let [span (edge-span source edge)]
    (cond
      (or (true? expression) (false? expression))
      [{:tag :literal :type "Bool" :span span :value expression} "Bool"]

      (integer? expression)
      (let [value (bigint expression)]
        (when-not (<= min-i64 value max-i64)
          (reject! :integer-out-of-range {:value (str value) :span span}))
        [{:tag :literal :type "I64" :span span :value value} "I64"])

      (symbol? expression)
      (if-let [{:keys [name type ordinal]} (get environment expression)]
        [{:tag :local :type type :span span :name name :ordinal ordinal} type]
        (reject! :unresolved-local {:name (str expression) :span span}))

      (and (seq? expression) (= 'if (first expression)))
      (do
        (when-not (= 4 (count expression))
          (reject! :invalid-if-arity {:count (count expression) :span span}))
        (let [[_ test then else] expression
              edges (occs expression)
              _ (when-not (= [:operator :operand :operand :operand]
                             (mapv :role edges))
                  (reject! :invalid-if-occurrences
                           {:form-id (child-id expression)
                            :roles (mapv :role edges)}))
              [test-ast test-type]
              (compile-expression source test (child-edge expression 1)
                                  environment next-ordinal)
              [then-ast then-type]
              (compile-expression source then (child-edge expression 2)
                                  environment next-ordinal)
              [else-ast else-type]
              (compile-expression source else (child-edge expression 3)
                                  environment next-ordinal)]
          (when-not (= "Bool" test-type)
            (reject! :non-boolean-condition {:type test-type
                                             :span (edge-span source (child-edge expression 1))}))
          (when-not (= then-type else-type)
            (reject! :inconsistent-if-branches
                     {:then-type then-type :else-type else-type :span span}))
          [{:tag :if :type then-type :span span
            :test test-ast :then then-ast :else else-ast}
           then-type]))

      (and (seq? expression) (= 'let (first expression)))
      (do
        (when-not (= 3 (count expression))
          (reject! :invalid-let-arity {:count (count expression) :span span}))
        (let [[_ pairs body] expression]
          (when-not (vector? pairs)
            (reject! :expected-let-binding-vector {:span span}))
          (when (odd? (count pairs))
            (reject! :odd-let-binding-vector {:count (count pairs) :span span}))
          (let [pair-edges (exact-form-edges pairs :vector-item)
                expression-edges (occs expression)]
            (when-not (and (= (count pairs) (count pair-edges))
                           (= [:operator :operand :operand]
                              (mapv :role expression-edges)))
              (reject! :invalid-let-occurrences
                       {:form-id (child-id expression)
                        :binding-edge-count (count pair-edges)
                        :roles (mapv :role expression-edges)}))
            (loop [index 0 lexical-environment environment bindings []]
              (if (= index (count pairs))
                (let [[body-ast body-type]
                      (compile-expression source body (child-edge expression 2)
                                          lexical-environment next-ordinal)]
                  [{:tag :let :type body-type :span span
                    :bindings bindings :body body-ast}
                   body-type])
                (let [binder (nth pairs index)
                      initializer (nth pairs (inc index))
                      binder-edge (nth pair-edges index)
                      initializer-edge (nth pair-edges (inc index))
                      binder-name (name-text binder)
                      ordinal @next-ordinal
                      _ (swap! next-ordinal inc)
                      binder-span (plain-name-span source binder-edge binder-name)
                      [initializer-ast initializer-type]
                      (compile-expression source initializer initializer-edge
                                          lexical-environment next-ordinal)
                      binding {:name binder-name :type initializer-type
                               :span binder-span :init initializer-ast}
                      next-environment
                      (assoc lexical-environment binder
                             {:name binder-name :type initializer-type
                              :ordinal ordinal})]
                  (recur (+ index 2) next-environment
                         (conj bindings binding))))))))

      :else
      (reject! :unsupported-expression
               {:value (pr-str expression) :span span}))))

(defn facts
  "Return exact source-side locations and a typed scalar AST for Stage0 forms.

  `forms` and `records` must be the fresh, validated values returned together
  by U01 Stage0. Root records supply the top-level form span that the
  occurrence sidecars intentionally do not repeat. The returned facts are not
  C6--C10 evidence and do not authorize compilation."
  [source-path text forms records]
  (when-not (and (string? source-path) (string? text) (vector? forms))
    (reject! :invalid-input-shape
             {:source-path-type (type source-path)
              :text-type (type text) :forms-type (type forms)
              :records-type (type records)}))
  (when-not (and (vector? records) (= (count records) (count forms)))
    (reject! :stage0-root-count-mismatch
             {:record-count (when (coll? records) (count records))
              :form-count (count forms)}))
  (doseq [[record form] (map vector records forms)]
    (when-not (and (identical? (:form record) form)
                   (= (:form-id record) (child-id form))
                   (= source-path (get-in record [:span :source])))
      (reject! :stage0-root-association-mismatch
               {:record-form-id (:form-id record)
                :form-form-id (child-id form)
                :record-source (get-in record [:span :source])
                :source-path source-path})))
  (let [source (source-bytes text)]
    (when-not (= 2 (count forms))
      (reject! :expected-namespace-and-function {:form-count (count forms)}))
    (let [[namespace-form function-form] forms]
      (when-not (and (seq? namespace-form) (= 'ns (first namespace-form))
                     (seq? function-form) (= 'defn (first function-form))
                     (= 'choose (second function-form)))
        (reject! :expected-choose-module
                 {:namespace-form (pr-str namespace-form)
                  :function-form (pr-str function-form)}))
      (let [export-clauses
            (keep (fn [edge]
                    (let [value (:value edge)]
                      (when (and (seq? value) (= :exports (first value))) value)))
                  (occs namespace-form))]
        (when-not (= 1 (count export-clauses))
          (reject! :expected-one-export-clause
                   {:export-clause-count (count export-clauses)}))
        (let [export-clause (first export-clauses)
              export-vector (second export-clause)]
          (when-not (and (vector? export-vector)
                         (= 1 (count export-vector))
                         (= 'choose (first export-vector)))
            (reject! :expected-choose-export {:exports export-vector}))
          (let [export-edge (first (exact-form-edges export-vector :vector-item))
                function-record
                (first (filter #(= (child-id function-form) (:form-id %)) records))]
            (when-not function-record
              (reject! :missing-function-root-record
                       {:form-id (child-id function-form)}))
            (when-not (= 4 (count function-form))
              (reject! :invalid-defn-arity {:count (count function-form)}))
            (let [[_ _ parameters body] function-form
                  _ (when-not (= [:operator :operand :operand :operand]
                                 (mapv :role (occs function-form)))
                      (reject! :invalid-defn-occurrences
                               {:roles (mapv :role (occs function-form))}))
                  parameter-facts (parameter-facts source parameters)
                  _ (when-not (= 3 (count (set (map :name parameter-facts))))
                      (reject! :duplicate-parameter-name
                               {:names (mapv :name parameter-facts)}))
                  environment
                  (into {}
                        (map-indexed
                         (fn [ordinal parameter]
                           [parameter {:name (:name (nth parameter-facts ordinal))
                                       :type (:type (nth parameter-facts ordinal))
                                       :ordinal ordinal}])
                         parameters))
                  next-ordinal (atom (count parameter-facts))
                  [body-ast body-type]
                  (compile-expression source body
                                      (child-edge function-form 3)
                                      environment next-ordinal)
                  _ (when-not (= "I64" body-type)
                      (reject! :choose-result-type-mismatch
                               {:expected "I64" :actual body-type}))]
              {:text text
               :digest (str "sha256:" (digest/sha256-hex text))
               :export-span (edge-span source export-edge)
               :function-span (root-span source function-record)
               :parameters parameter-facts
               :body body-ast})))))))
