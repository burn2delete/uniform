(ns uniform.compiler.checked-core-identity
  "Deterministic local producer-to-semantic correspondence for scalar-select.0.

  U02's sealed scalar producer has no native digest-keyed C6 node vector. This
  adapter derives explicitly local scalar producer IDs from immutable checked
  records and authenticated source/C5 coordinates. It does not claim identity
  with the historical C6 selector or invent a truth-normalization node."
  (:require [clojure.string :as str]
            [uniform.compiler.uc01 :as uc01])
  (:import [java.io File]))

(def ^:private report-kind "uniform.export.subjects.0")
(def ^:private producer-kind "uniform.scalar-producer.0")

(defn- reject! [reason data]
  (throw (ex-info (str "Checked Core identity projection: " (name reason))
                  (assoc data :id (str "U03-" (str/upper-case (name reason)))))))

(defn- require! [ok reason data]
  (when-not ok (reject! reason data)))

(defn- digest! [x where]
  (require! (uc01/digest-string? x) :digest-shape {:where where :value x})
  x)

(defn physical-receipt
  "The file key and canonical path are private replay data. Use the source
   parent as the workspace for the single-source application."
  [{:keys [^String path content-hash file-key]} package]
  (let [source (get-in package ["provenance" "sources" 0])
        _ (require! (and (string? file-key) (seq file-key)) :physical-file {})
        _ (require! (= content-hash (get source "digest")) :physical-content {})
        binding {"fileId" file-key "path" path "source" (get source "id")
                 "digest" content-hash}
        physical {"workspace" (.getParent (File. path)) "bindings" [binding]
                  "sourceId" (get-in package ["integrity" "sourceId"])
                  "provenanceId" (get-in package ["integrity" "provenanceId"])}]
    {:physical physical :physical-id (uc01/identity "physical" physical)}))

(defn- ntext [x]
  (require! (integer? x) :integer-shape {:value x})
  (str x))

(defn- type-text [x where]
  (let [type (cond (string? x) x (or (symbol? x) (keyword? x)) (name x))]
    (require! (contains? #{"Bool" "I64"} type) :scalar-type {:where where :value x})
    type))

(defn- expression-op [node]
  (or (:op node) (:tag node)))

(defn- span-text [span where]
  (require! (and (vector? span) (= 2 (count span))
                 (every? integer? span) (<= 0 (first span) (second span)))
            :span-shape {:where where :span span})
  (mapv ntext span))

(defn- children [{:keys [test then else bindings body] :as node}]
  (case (expression-op node)
    :if [test then else]
    :let (vec (concat (map :init bindings) [body]))
    (:literal :local) []
    (reject! :unsupported-expression {:tag (expression-op node)})))

(defn- preorder [root]
  (loop [todo [root] out []]
    (if-let [node (peek todo)]
      (recur (into (pop todo) (reverse (children node))) (conj out node))
      out)))

(defn- binder-preorder [root]
  ;; A binder precedes its own initializer, then the next binder. An explicit
  ;; work list avoids copying all nested binder vectors at every parent.
  (loop [todo [[:expr root]] out []]
    (if-let [[kind item] (peek todo)]
      (let [rest-work (pop todo)]
        (if (= kind :binder)
          (recur rest-work (conj out item))
          (let [more (if (= :let (expression-op item))
                       (concat (mapcat (fn [b] [[:binder b] [:expr (:init b)]]) (:bindings item))
                               [[:expr (:body item)]])
                       (map #(vector :expr %) (children item)))]
            (recur (into rest-work (reverse more)) out))))
      out)))

(defn- producer-bindings [function]
  (vec (concat (:parameters function) (binder-preorder (:body function)))))

(defn- producer-facts [function]
  (let [bindings (producer-bindings function)
        nodes (preorder (:body function))]
    {:bindings (mapv :facts bindings) :nodes (mapv :facts nodes)}))

(defn- origin-table [package]
  (let [origins (get-in package ["provenance" "origins"])
        by-site (into {} (map (juxt #(get % "site") identity) origins))]
    (require! (and (vector? origins)
                   (= (count origins) (count by-site)
                      (count (distinct (map #(get % "id") origins)))))
              :origin-closure {})
    by-site))

(defn- c5-function! [resolved function]
  (let [matches (filterv #(= (:form function) (:function-form-id %))
                         (:declarations resolved))
        declaration (first matches)]
    (require! (and (= 1 (count matches)) declaration
                   (= (:syntax function) (:function-syntax-id declaration))
                   (= (:binding function)
                      (:function-binding-id declaration))
                   (= (str (:name function)) (str (:name declaration))))
              :c5-function-join
              {:form (:form function) :syntax (:syntax function)
               :match-count (count matches) :declaration declaration})
    (digest! (:function-binding-id declaration) :c5-function-binding)
    declaration))

(defn- source-coordinate! [resolved fact where]
  (let [form (:form fact)
        root-coordinate (get-in resolved [:coordinates form])
        function-declaration (when (= :function where)
                               (c5-function! resolved fact))
        coordinate (cond-> root-coordinate
                     root-coordinate
                     (assoc :root-syntax-id (:projected-syntax-id root-coordinate))
                     function-declaration
                     (assoc :projected-syntax-id (:function-syntax-id function-declaration)
                            :coordinate-kind :c5-function-declaration)
                     (and root-coordinate (not function-declaration))
                     (assoc :coordinate-kind :sh07-form))]
    (require! (and (some? form) (seq (str form))
                   (uc01/digest-string? (:syntax fact)) coordinate
                   (uc01/digest-string? (:root-syntax-id coordinate))
                   (= (:syntax fact) (:projected-syntax-id coordinate))
                   (uc01/digest-string? (:projected-syntax-id coordinate))
                   (uc01/digest-string? (:projected-form-id coordinate))
                   (vector? (:span fact)))
              :source-coordinate {:where where :fact fact :coordinate coordinate})
    (span-text (:span fact) where)
    coordinate))

(defn- check-source-text! [source reason]
  (require! (and (string? (:text source))
                 (= (:digest source) (uc01/sha256 (uc01/utf8-bytes (:text source)))))
            reason {}))

(defn- producer-context! [{:keys [checked-core verification resolved source]}]
  (let [function (:function checked-core)
        binders (producer-bindings function)
        nodes (preorder (:body function))
        facts (producer-facts function)
        function-coordinate (source-coordinate! resolved function :function)
        binding-coordinates (mapv #(source-coordinate! resolved % :binding)
                                  (:bindings facts))
        site-coordinates (mapv #(source-coordinate! resolved % :site) (:nodes facts))
        source-digest (:digest source)]
    (require! (and (= :uniform/checked-core-selector (:kind checked-core))
                   (= :uniform/c6-c10-resolved-scalar-functions-v1 (:kind resolved))
                   (= source-digest (:source-content-hash resolved))
                   (= source-digest (get-in checked-core [:parents :source]))
                   (= (:sh06-artifact-id resolved) (get-in checked-core [:parents :c5]))
                   (= (:projection-binding resolved) (get-in checked-core [:parents :projection]))
                   (= (:sh06-semantic-projection-id resolved)
                      (get-in checked-core [:parents :resolution]))
                   (= :passed (:status verification))
                   (= :uniform-source (:semantic-authority verification))
                   (map? (:coordinates resolved))
                   (vector? (:bindings resolved)) (vector? (:resolutions resolved))
                   (vector? (:declarations resolved)))
              :producer-context {:kind (:kind checked-core) :resolved (:kind resolved)})
    (digest! (:artifact-id checked-core) :producer-core)
    (digest! (:id verification) :producer-report)
    (digest! (:sh06-artifact-id resolved) :c5-artifact)
    (digest! (:projection-binding resolved) :c5-projection-binding)
    (digest! (:sh06-semantic-projection-id resolved) :c5-semantic-projection)
    (digest! source-digest :source)
    {:function function :binders binders :nodes nodes :facts facts :resolved resolved
     :function-coordinate function-coordinate
     :binding-coordinates binding-coordinates :site-coordinates site-coordinates}))

(defn- node-reference [node-by-form node]
  (let [form (get-in node [:facts :form])]
    (get node-by-form form)))

(defn- check-node-payload! [producer-node canonical-node node-by-form
                           binding-by-form binders producer-binders package-constants index]
  (let [tag (expression-op producer-node)
        type (type-text (get-in producer-node [:facts :type]) [:site index])
        data (get canonical-node "data")
        subject (get canonical-node "id")
        child-id #(node-reference node-by-form %)]
    (case tag
      :if
      (require! (= {"else" (child-id (:else producer-node))
                    "test" (child-id (:test producer-node))
                    "then" (child-id (:then producer-node)) "truth" "Bool"}
                   data)
                :if-payload {:index index :data data})

      :let
      (let [expected-bindings
            (mapv (fn [binding]
                    {"binder" (get binding-by-form (get-in binding [:facts :form]))
                     "init" (child-id (:init binding))})
                  (:bindings producer-node))]
        (require! (= {"bindings" expected-bindings
                      "body" (child-id (:body producer-node))} data)
                  :let-payload {:index index :data data :expected expected-bindings}))

      :local
      (let [ordinal (:ordinal producer-node)
            expected-binder (get-in binders [ordinal "id"])
            expected-name (:name (get producer-binders ordinal))]
        (require! (and (integer? ordinal) expected-binder
                       (= expected-binder (get data "binding"))
                       (= expected-name (:name producer-node)))
                  :local-payload {:index index :data data :ordinal ordinal
                                  :expected-binder expected-binder
                                  :name (:name producer-node)
                                  :expected-name expected-name}))

      :literal
      (let [constant-id (get data "constant")
            constant (some #(when (= constant-id (get % "id")) %)
                           package-constants)
            expected (if (= "Bool" type)
                       {"tag" "bool" "value" (:value producer-node)}
                       {"tag" "int" "value" (str (:value producer-node))})]
        (require! (and constant (= type (get constant "type"))
                       (= expected (get constant "datum")))
                  :literal-payload {:index index :constant constant :expected expected}))

      (reject! :unsupported-expression {:tag tag :subject subject}))))

(defn- record-facts! [{:keys [package checked-core verification resolved source]}]
  (let [function (:function checked-core)
        nodes (preorder (:body function))
        binders (producer-bindings function)
        facts (producer-facts function)
        core (get package "core")
        canonical-nodes (get core "nodes")
        canonical-binders (get core "bindings")
        canonical-constants (get core "constants")
        node-by-form (into {} (map-indexed
                               (fn [index [_ fact]] [(:form fact) (str "n" index)])
                               (map vector nodes (:nodes facts))))
        binding-by-form (into {} (map (fn [[index fact]] [(:form fact) (str "b" index)])
                                      (map-indexed vector (:bindings facts))))
        source-digest (:digest source)]
    (require! (and (= (count node-by-form) (count nodes))
                   (= (count binding-by-form) (count binders)))
              :duplicate-source-coordinate {})
    (require! (= (get-in package ["integrity" "coreId"])
                 (uc01/identity "core" core)) :core-identity {})
    (require! (= (get-in package ["integrity" "provenanceId"])
                 (uc01/identity "provenance" (get package "provenance")))
              :provenance-identity {})
    (require! (= (get-in package ["integrity" "sourceId"])
                 (uc01/identity "source"
                                {"sources" (get-in package ["provenance" "sources"])
                                 "policy" (get-in package ["provenance" "policy"])}))
              :source-identity {})
    (require! (and (= :uniform/checked-core-selector (:kind checked-core))
                   (= :uniform/c6-c10-resolved-scalar-functions-v1 (:kind resolved))
                   (= source-digest (:source-content-hash resolved))
                   (map? (:coordinates resolved))
                   (vector? (:bindings resolved)) (vector? (:resolutions resolved)))
              :resolved-context {:kind (:kind resolved)})
    (digest! (:artifact-id checked-core) :producer-core)
    (digest! (:id verification) :producer-report)
    (digest! source-digest :source)
    (require! (and (= source-digest (get-in checked-core [:parents :source]))
                   (= source-digest (get-in package ["provenance" "sources" 0 "digest"]))
                   (= (:sh06-artifact-id resolved) (get-in checked-core [:parents :c5]))
                   (= :passed (:status verification))
                   (= :uniform-source (:semantic-authority verification))
                   (= (str (:name function)) (get-in core ["declarations" 0 "name"]))
                   (= (get-in core ["declarations" 0 "function"])
                      (get-in core ["functions" 0 "id"]))
                   (= (:function-span source) (:span function))
                   (= (count binders) (count canonical-binders))
                   (= (count nodes) (count canonical-nodes))
                   (= 1 (count (get core "functions"))))
              :scalar-shape {:binders (count binders) :nodes (count nodes)})
    (doseq [[i fact] (map-indexed vector (concat (:bindings facts) (:nodes facts)))]
      (span-text (:span fact) i))
    (doseq [[i [binder fact]] (map-indexed vector (map vector canonical-binders (:bindings facts)))]
      (require! (= [(str "b" i) (get binder "type") (:span fact)]
                   [(get binder "id")
                    (type-text (get-in binders [i :facts :type]) [:binding i])
                    (get-in binders [i :facts :span])])
                :binder-record {:index i :binder binder :fact fact}))
    (doseq [[i [producer-node fact canonical-node]]
            (map-indexed vector (map vector nodes (:nodes facts) canonical-nodes))]
      (require! (= [(str "n" i) (name (expression-op producer-node))
                    (type-text (get-in producer-node [:facts :type]) [:site i])
                    (:span fact)]
                   [(get canonical-node "id") (get canonical-node "tag")
                    (get canonical-node "type") (get-in producer-node [:facts :span])])
                :site-record {:index i :producer producer-node :canonical canonical-node})
      (check-node-payload! producer-node canonical-node node-by-form
                           binding-by-form canonical-binders binders canonical-constants i))
    facts))

(defn- input-digests [{:keys [checked-core verification resolved source]}]
  (let [parents (:parents checked-core)
        xs [(get parents :source) (get parents :c2) (get parents :c3)
            (get parents :c4) (get parents :c5) (:projection-binding resolved)
            (:sh06-semantic-projection-id resolved)
            (:artifact-id checked-core) (:id verification)]]
    (require! (every? uc01/digest-string? xs) :producer-inputs {:inputs xs})
    (require! (= (first xs) (:digest source)) :producer-source {})
    xs))

(defn- child-digest [digests child]
  (let [form (get-in child [:facts :form])]
    (digest! (get digests form) [:child form])))

(defn- declaration-record [binding]
  {"name" (str (:name binding))
   "type" (type-text (get-in binding [:facts :type]) :producer-binder)
   "binding" (str (:binding binding))
   "span" (span-text (get-in binding [:facts :span]) :producer-binder)})

(defn- producer-expression-record [digests node]
  (let [op (expression-op node)
        base {"tag" (name op)
              "type" (type-text (get-in node [:facts :type]) :producer-expression)
              "span" (span-text (get-in node [:facts :span]) :producer-expression)}
        child #(child-digest digests %)]
    (case op
      :literal (assoc base "value" (if (integer? (:value node))
                                     (str (:value node)) (:value node)))
      :local (assoc base "name" (str (:name node))
                    "ordinal" (ntext (:ordinal node))
                    "use" (some-> (:use node) str))
      :if (assoc base "test" (child (:test node)) "then" (child (:then node))
                 "else" (child (:else node)))
      :let (assoc base
                  "bindings" (mapv #(assoc (declaration-record %) "init" (child (:init %)))
                                   (:bindings node))
                  "body" (child (:body node)))
      (reject! :unsupported-expression {:tag op}))))

(defn- producer-binding-record [digests binding index]
  (cond-> (assoc (declaration-record binding) "index" (ntext index))
    (:init binding) (assoc "init" (child-digest digests (:init binding)))))

(defn- producer-function-record [digests bindings function]
  {"name" (str (:name function)) "result" (type-text (:result function) :producer-function)
   "effects" (mapv str (:effects function))
   "capabilities" (mapv str (:capabilities function))
   "exits" (mapv str (:exits function))
   "parameters" (mapv :node (take (count (:parameters function)) bindings))
   "body" (child-digest digests (:body function))})

(defn- producer-id [kind producer-core producer-report stage class index record fact coordinate]
  (uc01/identity kind
                 {"producerCore" producer-core "producerReport" producer-report
                  "stage" stage "class" class "index" (ntext index)
                  "producer" record
                  "sourceCoordinate" {"c2FormId" (str (:form fact))
                                       "coordinateKind" (name (:coordinate-kind coordinate))
                                       "rootSyntaxId" (:root-syntax-id coordinate)
                                       "projectedFormId" (:projected-form-id coordinate)
                                       "projectedSyntaxId" (:projected-syntax-id coordinate)}
                  "syntax" (str (:syntax fact))
                  "span" (span-text (:span fact) :producer-id)}))

(defn- rule-id [class record]
  (case class
    "function" "L0.1.fn"
    "binder" (if (= "param" (get record "role")) "L0.1.fn" "L0.1.let")
    "site" (case (get record "tag")
             "if" "L0.1.if" "let" "L0.1.let"
             "local" "L0.1.local" "literal" "L0.1.literal"
             (reject! :unknown-site-rule {:record record}))
    (reject! :unknown-row-class {:class class})))

(defn- node-operands [record]
  (let [data (get record "data")]
    (case (get record "tag")
      "if" [(get data "test") (get data "then") (get data "else")]
      "let" (vec (concat (map #(get % "init") (get data "bindings"))
                         [(get data "body")]))
      ("literal" "local") []
      (reject! :unknown-node-tag {:record record}))))

(defn- identity-entries [input context]
  (let [{:keys [checked-core verification]} input
        {:keys [function binders nodes facts function-coordinate
                binding-coordinates site-coordinates]} context
        producer-core (:artifact-id checked-core)
        producer-report (:id verification)
        entry (fn [class producer-class index position record fact coordinate]
                {:index position :producer-index index :class class :producer-class producer-class
                 :node (digest! (producer-id "scalar-producer-node" producer-core producer-report
                                             "C6-C10" producer-class index record fact coordinate)
                                [class index])
                 :origin (digest! (producer-id "scalar-producer-origin" producer-core producer-report
                                               "C5" "source-origin" position {"kind" "source-origin"}
                                               fact coordinate)
                                  [:origin position])
                 :producer-record record :source-fact fact})
        ;; Reverse preorder places every operand before its parent. The C5
        ;; form key is local to this verified tree. Keep only digest edges in
        ;; the receipt, while retaining the original preorder for all indices.
        [digests reversed]
        (reduce
         (fn [[known entries] index]
           (let [fact (nth (:nodes facts) index)
                 key (:form fact)
                 _ (require! (not (contains? known key)) :duplicate-site-form {:index index})
                 record (producer-expression-record known (nth nodes index))
                 row (entry "site" "expression" index (+ 1 (count binders) index)
                            record fact (nth site-coordinates index))]
             [(assoc known key (:node row)) (conj entries row)]))
         [{} []] (range (dec (count nodes)) -1 -1))
        binding-entries
        (mapv (fn [i binding fact coordinate]
                (entry "binder" "binding" i (inc i)
                       (producer-binding-record digests binding i) fact coordinate))
              (range) binders (:bindings facts) binding-coordinates)
        function-entry (entry "function" "function" 0 0
                              (producer-function-record digests binding-entries function)
                              (select-keys function [:form :syntax :span]) function-coordinate)]
    (into (into [function-entry] binding-entries) (rseq reversed))))

(defn- record-identities [input]
  (let [entries (identity-entries input (producer-context! input))]
    (require! (= (count entries)
                 (count (distinct (map :node entries)))
                 (count (distinct (map :origin entries))))
              :producer-collision {})
    entries))

(defn producer-identities
  "Return local scalar producer IDs and their exact source/Core subjects for
   the binding projection. This derivation has no portable package input;
   IDs are not historical native C6 node IDs."
  [input]
  (require! (every? map? (map input [:checked-core :verification :resolved :source]))
            :input-shape {})
  (check-source-text! (:source input) :producer-context)
  (record-identities input))

(defn- resolution-index-projection [resolved checked-core c5-artifact]
  (let [rows (:resolutions resolved)
        definitions (mapv :binding-id (:bindings resolved))
        projection-binding (get-in checked-core [:parents :projection])
        semantic-id (:sh06-semantic-projection-id resolved)]
    (require! (and (vector? rows)
                   (every? uc01/digest-string? [c5-artifact projection-binding semantic-id])
                   (every? uc01/digest-string? definitions)
                   (= (count definitions) (count (distinct definitions)))
                   (= (count rows) (count (distinct (map :reference-syntax-id rows)))))
              :resolution-index-projection-input
              {:row-count (when (coll? rows) (count rows))
               :projection-binding projection-binding :semantic-id semantic-id})
    (let [projected-rows
          (mapv (fn [index row]
                  (require! (and (map? row) (uc01/digest-string? (:reference-syntax-id row))
                                 (uc01/digest-string? (:binding-id row)) (symbol? (:symbol row))
                                 (keyword? (:position row)) (keyword? (:resolution-order row)))
                            :resolution-index-row {:index index :row row})
                  {"index" (str index)
                   "syntaxId" (:reference-syntax-id row)
                   "bindingId" (:binding-id row)
                   "symbol" (str (:symbol row))
                   "position" (name (:position row))
                   "resolutionOrder" (name (:resolution-order row))})
                (range) rows)
          value {"kind" "uniform.c5-sh07-resolution-index-projection.0"
                 "version" "1"
                 "sourceArtifact" c5-artifact
                 "projectionBinding" projection-binding
                 "semanticProjectionId" semantic-id
                 "definitions" definitions
                 "rows" projected-rows}]
      value)))

(defn producer-views
  "Name the exact immutable tables addressed by typed C5 and C6 keys.
   C5 indices address all definitions and all resolution rows, including
   nonlocals. C6 indices address a single class in the scalar projection."
  [{:keys [resolved checked-core verification]} identities]
  (let [resolution (resolution-index-projection resolved checked-core
                                                (:sh06-artifact-id resolved))
        resolution-id (uc01/identity "uniform.c5-sh07-resolution-index-projection.v1"
                                     resolution)
        rows (fn [class]
               (mapv (fn [index row]
                       (require! (= index (:producer-index row))
                                 :class-index {:class class :index index})
                       {"node" (digest! (:node row) :subject-node)
                        "origin" (digest! (:origin row) :subject-origin)})
                     (range) (filter #(= class (:producer-class %)) identities)))
        subjects {"kind" "uniform.scalar-c6-index-projection.0"
                  "version" "1"
                  "sourceArtifact" (:artifact-id checked-core)
                  "freshReport" (:id verification)
                  "resolutionProjection" resolution-id
                  "functions" (rows "function")
                  "bindings" (rows "binding")
                  "expressions" (rows "expression")}]
    {:resolution-index-projection resolution
     :resolution-index-projection-id resolution-id
     :subject-index-projection subjects
     :subject-index-projection-id (uc01/identity "uniform.scalar-c6-index-projection.v1"
                                               subjects)}))

(defn- join-identities [package entries]
  (let [core (get package "core")
        origins (origin-table package)
        functions (get core "functions")
        binders (get core "bindings")
        nodes (get core "nodes")
        function-entries (filterv #(= "function" (:class %)) entries)
        binder-entries (filterv #(= "binder" (:class %)) entries)
        site-entries (filterv #(= "site" (:class %)) entries)
        all-records (concat functions binders nodes)
        expected-count (+ (count functions) (count binders) (count nodes))]
    (require! (and (= expected-count (count entries)) (= 1 (count functions))
                   (= (count binders) (count binder-entries))
                   (= (count nodes) (count site-entries)))
              :join-cardinality {:functions (count functions)
                                 :entries (count entries) :expected expected-count})
    (let [pairs (concat (map vector function-entries functions)
                        (map vector binder-entries binders)
                        (map vector site-entries nodes))]
      (require! (= expected-count (count (distinct (map #(get % "id") all-records))))
                :portable-subject-collision {})
      (mapv
       (fn [[entry record]]
         (let [subject (get record "id")
               origin (get origins subject)
               portable-origin (get origin "id")
               fact (:source-fact entry)]
           (require! (and subject origin portable-origin
                          (= (span-text (:span fact) subject)
                             [(get origin "start") (get origin "end")]))
                     :portable-join {:subject subject :record record :fact fact :origin origin})
           (assoc entry :subject subject
                  :portableOrigin portable-origin :portable-record record)))
       pairs))))

(defn- report-rows [input entries base-inputs]
  (let [binding-report-digest (:binding-report-digest input)
        _ (digest! binding-report-digest :binding-report)
        index-by-subject (into {} (map (juxt :subject :index) entries))]
    (mapv
     (fn [{:keys [index class subject node origin portableOrigin portable-record]}]
       (let [operand-subjects (case class
                                "function" (vec (concat (get-in portable-record ["cases" 0 "params"])
                                                        [(get-in portable-record ["cases" 0 "body"])]))
                                "site" (node-operands portable-record)
                                "binder" [])
             operands (mapv (fn [x]
                              (let [idx (get index-by-subject x)]
                                (require! (integer? idx) :operand-subject {:subject x})
                                (ntext idx))) operand-subjects)
             has-binding-input? (or (= "binder" class)
                                    (and (= "site" class) (= "local" (get portable-record "tag"))))
             inputs (cond-> base-inputs has-binding-input?
                      (conj binding-report-digest))]
         {"index" (ntext index) "node" node "origin" origin
          "operands" operands "class" class "subject" subject
          "portableOrigin" portableOrigin "rule" (rule-id class portable-record)
          "inputs" inputs}))
     entries)))

(defn- project-record
  [{:keys [package checked-core verification resolved source] :as input}]
  (require! (every? map? [package checked-core verification resolved source]) :input-shape {})
  (let [_ (record-facts! input)
        raw-entries (record-identities (select-keys input
                                                   [:checked-core :verification :resolved :source]))
        views (producer-views input raw-entries)
        base-inputs (conj (input-digests input)
                          (:resolution-index-projection-id views)
                          (:subject-index-projection-id views))
        producer-entries (join-identities package raw-entries)
        modules (get-in package ["core" "modules"])
        declarations (get-in package ["core" "declarations"])
        entry-roots (get-in package ["core" "entries"])
        roots (vec (concat
                    (map (fn [x] {"subject" (get x "id") "owner" "C5"
                                  "inputs" base-inputs}) modules)
                    (map (fn [x] {"subject" (get x "id") "owner" "C5"
                                  "inputs" base-inputs}) declarations)
                    (map (fn [x] {"subject" (get x "id") "owner" "C6"
                                  "inputs" base-inputs}) entry-roots)))
        report {"kind" report-kind
                "coreId" (get-in package ["integrity" "coreId"])
                "sourceId" (get-in package ["integrity" "sourceId"])
                "provenanceId" (get-in package ["integrity" "provenanceId"])
                "producerCore" (:artifact-id checked-core)
                "producerReport" (:id verification)
                "rows" (report-rows input producer-entries base-inputs)
                "roots" roots}
        bytes (uc01/canonical-bytes report)]
    {:identities raw-entries :views views
     :projection {:kind report-kind :report report :bytes bytes :digest (uc01/sha256 bytes)
                  :producer-kind producer-kind :historical-c6-equivalence? false}}))

(defn project
  "Return the exact S02 subjects report for a replayed U02 package.
   This source-facing API always checks the text against its digest."
  [input]
  (check-source-text! (:source input) :scalar-shape)
  (:projection (project-record input)))

(defn verify-local-projection!
  "Check U05's stored identities and complete ordered report by replaying
   the same payload and projection rules used by project. Bind the portable
   source digest and function origin without reading files. Only fresh
   producer replay can establish correspondence with the source text."
  [package producer]
  (let [function-id (get-in package ["core" "functions" 0 "id"])
        origin (get (origin-table package) function-id)
        source {:digest (get-in package ["provenance" "sources" 0 "digest"])
                :function-span (mapv #(parse-long (get origin %)) ["start" "end"])}
        {:keys [identities views projection]}
        (project-record {:package package :source source
                         :checked-core (:checked-core producer)
                         :verification (:verification producer)
                         :resolved (get-in producer [:parent-projection :resolved])
                         :binding-report-digest (:binding-report-digest producer)})]
    (require! (= identities (:producer-identities producer)) :local-identities {})
    (require! (= views (select-keys (:binding-producer-tables producer) (keys views)))
              :local-views {})
    (require! (and (= (:report projection) (:identity-report producer))
                   (= (:digest projection) (:identity-report-digest producer)))
              :local-report {})
    views))

(defn verify!
  "Rebuild and compare the complete report and canonical bytes from producer
   facts. This is a finite correspondence check, not a general correctness
   theorem."
  [input candidate]
  (let [expected (project input)]
    (require! (and (= (:kind expected) (:kind candidate))
                   (= (:report expected) (:report candidate))
                   (= (:digest expected) (:digest candidate))
                   (bytes? (:bytes candidate))
                   (java.util.Arrays/equals ^bytes (:bytes expected) ^bytes (:bytes candidate)))
              :report-mismatch {:expected (:digest expected)
                                :actual (:digest candidate)})
    true))
