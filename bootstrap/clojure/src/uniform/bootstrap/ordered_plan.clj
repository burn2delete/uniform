(ns uniform.bootstrap.ordered-plan
  "Structural join between the expanded forest and the hosted instruction
  tree. Walk even statically unselected branches. Never dispatch an operand."
  (:require [uniform.diagnostics :refer [fail!]]
            [uniform.reader :as reader]))

(def builtins
  '#{+ - * / = < > <= >= str pr-str hash-map vector list conj assoc get
     first second rest count build-read-declared-input})

(defn- reject! [id why]
  (fail! "C16-STALE" "Executable operand and ordered syntax disagree"
         {:stage :stage0-ordered-join :reason why :node-id id
          :remediation "Rebuild the whole plan from its source."}))

(defn- index [{:keys [nodes containers]}]
  (let [cs (into {} (map (juxt :node-id identity)) containers)]
    (into {}
          (map (fn [n]
                 (let [id (:id n) c (cs id)
                       refs (case (:kind n)
                              :form (:children n)
                              :map (into [] (mapcat (juxt :key :value)) (:entries c))
                              :set (:members c)
                              :vector (:items c)
                              :atom [])]
                   [id (assoc n :refs refs :ids (mapv :node-id refs))])))
          nodes)))

(defn- same-atom? [a b]
  ;; Numeric family, signed zero and decimal scale survive the interchange.
  ;; BigInt and Long with equal magnitude need not overflow the same way.
  (and (= (class a) (class b))
       (or (nil? a) (.equals ^Object a b))))

(defn- attached? [edge ref node]
  (and (= (:node-id ref) (:child-form-id edge))
       (= (:occurrence-id ref) (:occurrence-id edge))
       (= (:ordinal ref) (:ordinal edge))
       (= (get-in ref [:span :start-byte]) (get-in edge [:span :byte-start]))
       (= (get-in ref [:span :end-byte-exclusive]) (get-in edge [:span :byte-end]))
       (= (:expansion-path node) (:expansion-path edge))
       (= (peek (:expansion-path node)) (:direct-expansion-id edge))))

(defn check-forms!
  "The same sidecar must describe the actual operand sequence about to run.
  Lists and vectors have positional projections as well as edges. Do not use
  the host projection of a Map or Set for this comparison."
  [record forms]
  (let [by-id (index record)
        roots (rest (:expanded-root-node-ids record))]
    (letfn [(visit [id x]
              (let [{:keys [kind literal-value refs]} (by-id id)]
                (if (= :atom kind)
                  (when-not (same-atom? literal-value x) (reject! id :literal))
                  (let [edges (reader/ordered-occurrences x)]
                    (when-not (and ((case kind :form seq? :map map? :set set? :vector vector?) x)
                                   (vector? edges) (= (count refs) (count edges))
                                   (or (#{:map :set} kind) (= (count x) (count edges))))
                      (reject! id :syntax-arity))
                    (doseq [[edge ref] (map vector edges refs)]
                      (when-not (and (contains? edge :value)
                                     (attached? edge ref (by-id (:node-id ref))))
                        (reject! id :syntax-edge))
                      (visit (:node-id ref) (:value edge)))
                    (when (#{:form :vector} kind)
                      (doseq [[edge value] (map vector edges x)]
                        (when-not (or (identical? value (:value edge))
                                      (and (not (coll? value)) (same-atom? value (:value edge))))
                          (reject! id :positional-value))))))))]
      (when-not (= (count forms) (count roots)) (reject! nil :root-count))
      (doseq [[id form] (map vector roots forms)] (visit id form)))
    record))

(defn- datum [nodes id] (:literal-value (nodes id)))

(defn- function-root [nodes id]
  (let [[head name arg & rest] (:ids (nodes id))
        [fn-head params & fbody] (:ids (nodes arg))
        definition (datum nodes head)
        [parameters body] (cond (= 'defn definition) [arg rest]
                                (and (= 'def definition) (= 'fn (datum nodes fn-head)))
                                [params fbody])
        [type-op _ block] (:ids (nodes (first body)))
        wrapped? (and (= 'typed/return (datum nodes type-op)) (= 1 (count body)))]
    (when parameters
      [(datum nodes name)
       {:params (mapv #(datum nodes %) (:ids (nodes parameters)))
        :body (vec (if wrapped? (next (:ids (nodes block))) body))}])))

(defn- validate-atom! [id x locals instruction]
  (if (symbol? x)
    (when-not (and (contains? locals x) (= {:op :local :name x} instruction))
      (reject! id :lexical-reference))
    (when-not (and (= :literal (:op instruction))
                   (contains? instruction :value)
                   (same-atom? x (:value instruction)))
      (reject! id :literal))))

(defn check-instructions!
  "Validate the association of each instruction with its original expression,
  in addition to the per-operand integrity checksum. A new checksum cannot
  legitimize a reordered subtree, replaced literal or missing branch."
  [{:keys [occurrence-record functions]}]
  (let [nodes (index occurrence-record)
        defs (into {} (keep #(function-root nodes %)) (:expanded-root-node-ids occurrence-record))
        atom-of #(datum nodes %)]
    (letfn [(sequence! [ids expressions locals]
              (when-not (and (vector? expressions) (= (count ids) (count expressions)))
                (reject! (first ids) :instruction-count))
              (doseq [[id x] (map vector ids expressions)]
                (visit id x locals)))
            (visit [id {:keys [op args body bindings occurrences] :as expr} locals]
              (let [{:keys [kind literal-value refs ids]} (nodes id)]
                (case kind
                  :atom (validate-atom! id literal-value locals expr)
                  (:map :set :vector)
                  (do
                    (when-not (and (= (:container-id expr) id)
                                   (= op (case kind :map :map-literal :set :set-literal
                                                    :vector :vector-literal)))
                      (reject! id :collection-op))
                    (doseq [[ref edge] (map vector refs occurrences)]
                      (when-not (attached? edge ref (nodes (:node-id ref)))
                        (reject! id :plan-origin)))
                    (sequence! ids (if (= :map kind)
                                     (into [] (mapcat (juxt :key :value)) (:entries expr))
                                     (:items expr)) locals))
                  :form
                  (let [callee (atom-of (first ids))
                        xs (next ids)
                        expected (case callee
                                   if :if do :do let :let println :println
                                   quote (if (= :atom (:kind (nodes (first xs))))
                                           :quote :quoted-datum)
                                   (if (contains? builtins callee)
                                     :builtin-call :function-call))]
                    (when-not (= op expected) (reject! id :operator))
                    (case op
                      :quote
                      (when-not (and (contains? expr :value)
                                     (same-atom? (atom-of (first xs)) (:value expr)))
                        (reject! id :quote))
                      :quoted-datum
                      (when-not (= (first xs) (:datum-node-id expr))
                        (reject! id :quoted-datum))
                      :do (sequence! xs body locals)
                      :if (let [[test yes no] xs]
                            (visit test (:test expr) locals)
                            (visit yes (:then expr) locals)
                            (if no (visit no (:else expr) locals)
                                (validate-atom! id nil locals (:else expr))))
                      :let
                      (let [pairs (partition 2 (:ids (nodes (first xs))))]
                        (when-not (and (vector? bindings) (= (count bindings) (count pairs)))
                          (reject! id :binding-count))
                        (sequence!
                         (next xs) body
                         (reduce (fn [scope [[name init] binding]]
                                   (when-not (= (atom-of name) (:name binding))
                                     (reject! id :binding))
                                   (visit init (:expr binding) scope)
                                   (conj scope (atom-of name)))
                                 locals (map vector pairs bindings))))
                      :println (do
                                 (when-not (and (= :io/write (:effect expr))
                                                (= :io/stdout (:capability expr)))
                                   (reject! id :print-permission))
                                 (sequence! xs args locals))
                      (:builtin-call :function-call)
                      (do
                        (when-not (and (= callee (:function expr))
                                       (or (= op :builtin-call) (contains? defs callee)))
                          (reject! id :callee))
                        (sequence! xs args locals))))
                  (reject! id :unknown-node))))]
      (when-not (= (set (keys functions)) (set (keys defs))) (reject! nil :function-set))
      (doseq [[name {:keys [params body]}] defs]
        (let [f (get functions name)]
          (when-not (and (= name (:name f)) (= params (:params f))
                         (= (count params) (:arity f))
                         (= (count body) (:body-form-count f)))
            (reject! name :function-header))
          (sequence! body (:instructions f) (set params)))))))
