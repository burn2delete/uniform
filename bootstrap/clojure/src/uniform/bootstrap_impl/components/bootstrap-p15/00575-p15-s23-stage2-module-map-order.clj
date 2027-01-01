;; L2 source expression order, not a Map enumeration policy.  This context is
;; derived after original C5 verification and is never a public proof input.
(declare p15-s23-stage2-module-fail! sh06-resolution-semantic-span)

(def ^:private p15-s23-stage2-expression-map-key-forbidden-operators
  '#{def defn fn defconst match try syntax-quote
     println do if let loop recur throw quote host-reflect})

(defn- p15-s23-stage2-expression-map-key?
  "Recognize only an authenticated ordinary call shape; never evaluate it here."
  [value]
  (and (seq? value)
       (symbol? (first value))
       (not (contains? p15-s23-stage2-expression-map-key-forbidden-operators
                       (first value)))))

(defn- reader-ordered-children [record index fail]
  ;; SH03's authenticated, flat C2 projection has ordered child IDs but
  ;; no host metadata. Derive local edges only from this explicit sequence.
  ;; The original C2/C5 artifacts are neither rewritten nor resealed.
  (let [parent (:form-id record)
        kind (:kind record)
        begin (get-in record [:span :byte-start])
        end (get-in record [:span :byte-end])
        children (:children record)]
    (when-not (and (some? parent) (some? (:source-id record))
                   (= :uniform-sh03-reader (get-in record [:origin :reader]))
                   (= :clojure-c2-compatibility-adapter (get-in record [:origin :projection]))
                   (vector? children)
                   (integer? begin) (integer? end) (<= 0 begin) (< begin end))
      (fail :map-source-child-link record))
    (loop [i 0 previous begin edges []]
      (if (= i (count children))
        edges
        (let [id (nth children i)
              child (get index id)
              from (get-in child [:span :byte-start])
              to (get-in child [:span :byte-end])]
          (when-not (and (some? id) (contains? child :value)
                         (= (:source-id record) (:source-id child))
                         (= parent (:parent-form-id child))
                         (integer? from) (integer? to) (<= previous from) (< from to) (<= to end))
            (fail :map-source-child-link record))
          (recur (inc i) to
                 (conj edges
                       (cond-> {:occurrence-id [parent i] :ordinal i
                                :form-id id :child-form-id id :value (:value child)
                                :span (:span child) :origin (:origin child)
                                :role (case kind
                                        :map (if (even? i) :map-key :map-value)
                                        :set :set-item
                                        :vector :vector-item
                                        :list (if (zero? i) :operator :operand)
                                        :metadata-wrapper (if (zero? i) :metadata :target)
                                        :operand)}
                         (= :map kind) (assoc :pair-ordinal (quot i 2))))))))))

(defn p15-s23-stage2-module-map-order [source]
  (let [c2 (get-in source [:artifact :sh05-macro-artifact :uniform-macro-boundary
                           :authenticated-sh04-artifact :c2-reader-artifact])
        records (:form-tree c2) index (into {} (map (juxt :form-id identity)) records)
        sh03? (and (= :uniform/stage0-c2-reader-document-artifact (:kind c2))
                   (not-any? #(contains? % :ordered-occurrences) records))
        orders (atom {}) used (atom #{})
        fail (fn [reason record]
               (p15-s23-stage2-module-fail! reason {:source-path (:source-path source)
                                                   :source-form-id (:form-id record)}))]
    (when-not (and (vector? records) (= (count records) (count index)))
      (fail :map-source-form-bijection nil))
    (letfn [(children [record]
              (let [ids (:children record)
                    occurrences (if (or sh03?
                                       (not (vector? (:ordered-occurrences record))))
                                  (reader-ordered-children record index fail)
                                  (:ordered-occurrences record))]
                (when-not (and (vector? ids) (= (count ids) (count (set ids)))
                               (vector? occurrences) (= (count occurrences) (count ids))
                               (every? #(= (:form-id record) (:parent-form-id (get index %))) ids))
                  (fail :map-source-child-link record))
                (mapv (fn [ordinal id occurrence]
                        (let [child (get index id)]
                          (when-not (and (= ordinal (:ordinal occurrence))
                                         (= [(:form-id record) ordinal] (:occurrence-id occurrence))
                                         (= id (:form-id occurrence) (:child-form-id occurrence))
                                         (= (:value child) (:value occurrence)))
                            (fail :map-source-occurrence-link record))
                          (assoc child :occurrence occurrence)))
                      (range) ids occurrences)))
            (edge-role? [item role ordinal]
              (and (= role (get-in item [:occurrence :role]))
                   (= ordinal (get-in item [:occurrence :ordinal]))))
            (unwrap [record]
              (loop [record record seen #{}]
                (when (or (nil? record) (contains? seen (:form-id record)))
                  (fail :map-source-occurrence-missing record))
                (if (= :metadata-wrapper (:kind record))
                  (let [items (children record)]
                    (when-not (= 2 (count items)) (fail :map-source-metadata-shape record))
                    (recur (second items) (conj seen (:form-id record)))) record)))
            (walk [record value function path]
              (let [record (unwrap record) items (children record) kind (:kind record)]
                (when (contains? @used (:form-id record)) (fail :map-source-occurrence-duplicate record))
                (swap! used conj (:form-id record))
                (when-not (= (:value record) value) (fail :map-source-value-mismatch record))
                (cond
                  (and (seq? value) (= 'quote (first value)))
                  (when-not (and (= 2 (count value))
                                 (or (and (= :abbreviation kind) (= :quote (:abbrev record)) (= 1 (count items)))
                                     (and (= :list kind) (= 2 (count items)))))
                    (fail :map-source-quote-shape record))
                  (map? value)
                  (let [pairs (mapv vec (partition 2 items))
                        keys (mapv #(get-in % [0 :value]) pairs)
                        values (mapv #(get-in % [1 :value]) pairs)
                        source-entries (mapv vector keys values)
                        order (vec (range (count pairs)))]
                    (when-not (and (= :map kind) (even? (count items))
                                   (= (count keys) (count value) (count (set keys)))
                                   (= (into {} (map vector keys values)) value)
                                   (every? true? (map-indexed
                                                  (fn [pair-ordinal [key-item value-item]]
                                                    (and (edge-role? key-item :map-key (* 2 pair-ordinal))
                                                         (edge-role? value-item :map-value (inc (* 2 pair-ordinal)))
                                                         (= pair-ordinal (get-in key-item [:occurrence :pair-ordinal])
                                                            (get-in value-item [:occurrence :pair-ordinal]))))
                                                  pairs))
                                   (every? #(case (:kind %)
                                              :keyword (keyword? (:value %))
                                              :string (string? (:value %))
                                              ;; Symbol keys are expressions whose
                                              ;; values are resolved in the same
                                              ;; local environment as the map
                                              ;; value.  Preserve the exact
                                              ;; native Symbol and source-key
                                              ;; equality; do not coerce them to
                                              ;; literal keys.
                                              :symbol (symbol? (:value %))
                                              ;; Ordinary call-shaped expression
                                              ;; keys are admitted only after the
                                              ;; authenticated C2 source/value,
                                              ;; child-link, occurrence and order
                                              ;; walks below.  This predicate is
                                              ;; structural and never host-evaluates
                                              ;; a key or whitelists a callee.
                                              :list (p15-s23-stage2-expression-map-key? (:value %))
                                              false) (map first pairs)))
                      (fail :map-source-distinct-literal-key-bijection record))
                    (swap! orders assoc [function path]
                           {:source-form-id (:form-id record) :source-children (:children record)
                            :host-keys keys :entry-order order
                            :source-entries source-entries})
                    (doseq [[pair slot [key value]] (map vector pairs order source-entries)]
                      (walk (first pair) key
                            function (conj path (* 2 slot)))
                      (walk (second pair) value
                            function (conj path (inc (* 2 slot))))))
                  (set? value)
                  (let [values (mapv :value items)]
                    (when-not (and (= :set kind) (= (count items) (count value) (count (set values)))
                                   (= (set values) value)
                                   (every? true? (map-indexed #(edge-role? %2 :set-item %1) items)))
                      (fail :map-source-set-bijection record))
                    (swap! orders assoc [function path]
                           {:source-form-id (:form-id record) :source-children (:children record)
                            :source-items values})
                    (doseq [[ordinal item] (map-indexed vector items)]
                      (walk item (get values ordinal) function (conj path ordinal))))
                  (or (seq? value) (vector? value))
                  (do (when-not (and (= (if (vector? value) :vector :list) kind) (= (count items) (count value)))
                        (fail :map-source-sequence-shape record))
                      (doseq [[slot item child] (map vector (range) items value)]
                        (walk item child function (conj path slot))))
                  (seq items) (fail :map-source-atomic-children record))))]
      (let [def-syntaxes-by-name (group-by #(second (:form %))
                                           (filter #(and (seq? (:form %)) (= 'def (first (:form %))))
                                                   (:syntax source)))
            defn-traces-by-output-id (group-by :output-syntax-id
                                               (filter #(= 'defn (:macro %))
                                                       (get-in source [:artifact :sh05-macro-artifact :macro-expansion-trace])))]
        (doseq [[name definition] (:functions source)]
          (let [syntaxes (vec (get def-syntaxes-by-name name))
                syntax (first syntaxes) record (unwrap (get index (get-in syntax [:source :form-id])))
                items (children record) original (:value record)
                expected (list 'def name (apply list 'fn (:params definition) (:body definition)))
                trace (vec (get defn-traces-by-output-id (:syntax/id syntax)))]
            (when-not (and (= 1 (count syntaxes) (count trace)) (= :list (:kind record))
                           (seq? original) (= 'defn (first original)) (= name (second original))
                           (= (:params definition) (nth original 2 nil))
                           (= (vec (drop 3 original)) (:body definition)) (= expected (:form syntax))
                           (= (count items) (+ 3 (count (:body definition)))))
              (fail :map-source-defn-transfer record))
            (doseq [[slot item value] (map vector (range) (drop 3 items) (:body definition))]
              (walk item value name [slot]))))))
    @orders))

(defn- stage2-map-occurrences [form path kind]
  (let [parent (or (:uniform.macro-expansion/node-id (meta form))
                   (:uniform.reader/form-id (meta form)))
        occurrences (uniform.reader/ordered-occurrences form)
        expected-role (case kind :map (fn [ordinal] (if (even? ordinal) :map-key :map-value))
                         :set (constantly :set-item))]
    (when-not (and (some? parent) (vector? occurrences)
                   (= (count occurrences) (count (set (map :child-form-id occurrences))))
                   (or (= :set kind) (even? (count occurrences)))
                   (= (mapv :ordinal occurrences) (vec (range (count occurrences))))
                   (every? true? (map-indexed
                                  (fn [ordinal occurrence]
                                    (and (= (expected-role ordinal) (:role occurrence))
                                         (= [parent ordinal] (:occurrence-id occurrence))
                                         (some? (:child-form-id occurrence))
                                         (= (:child-form-id occurrence)
                                            (or (:expanded-node-id occurrence) (:form-id occurrence)))
                                         (contains? occurrence :value)
                                         (if (= :set kind)
                                           (not (contains? occurrence :pair-ordinal))
                                           (= (quot ordinal 2) (:pair-ordinal occurrence)))))
                                  occurrences)))
      (p15-s23-stage2-module-fail! :map-source-order-missing {:callsite path :collection-kind kind}))
    occurrences))

(defn- stage2-map-occurrence-entries [form path]
  (let [occurrences (stage2-map-occurrences form path :map)]
    (mapv (fn [[key-occurrence value-occurrence]]
            [(:value key-occurrence) (:value value-occurrence)])
          (partition 2 occurrences))))

(defn p15-s23-stage2-module-map-entries [module form path]
  (let [has-context? (contains? module :p15-s23-stage2-map-order)
        row (when has-context?
              (get (:p15-s23-stage2-map-order module)
                   [(:p15-s23-sh07-enclosing-function module) path]))
        source-entries (if has-context?
                         (if (map? row) (:source-entries row)
                             (p15-s23-stage2-module-fail! :map-source-order-mismatch {:callsite path}))
                         (stage2-map-occurrence-entries form path))]
    (when-not (and (map? form) (vector? source-entries)
                   (= (count source-entries) (count form))
                   (= (count (map first source-entries)) (count (set (map first source-entries))))
                   (= (into {} source-entries) form)
                   (or (not has-context?)
                       (and (= source-entries (:source-entries row))
                            (= (mapv first source-entries) (:host-keys row))
                            (= (vec (range (count source-entries))) (:entry-order row)))))
      (p15-s23-stage2-module-fail! :map-source-order-mismatch {:callsite path}))
    (mapv (fn [ordinal [key value]] [ordinal key value]) (range) source-entries)))

(defn stage2-module-set-items [module form path]
  (let [has-context? (contains? module :p15-s23-stage2-map-order)
        row (when has-context?
              (get (:p15-s23-stage2-map-order module)
                   [(:p15-s23-sh07-enclosing-function module) path]))
        items (if has-context?
                (if (map? row) (:source-items row)
                    (p15-s23-stage2-module-fail! :map-source-order-mismatch {:callsite path}))
                (let [occurrences (stage2-map-occurrences form path :set)]
                  (mapv :value occurrences)))]
    (when-not (and (set? form) (vector? items)
                   (= (count items) (count form) (count (set items)))
                   (= (set items) form)
                   (or (not has-context?) (= items (:source-items row))))
      (p15-s23-stage2-module-fail! :map-source-order-mismatch {:callsite path}))
    items))

(defn- p15-s23-stage2-reference-owner-span [reference]
  ;; C5 retains the enclosing C4 syntax span alongside exact R2 tokens.
  ;; Bundle membership is by owner. The map walk still verifies every
  ;; ordered reference ID, ordinal, role and path before routing a call.
  (let [span (:source-span reference)]
    (get-in span [:reader-occurrence :owner-span] span)))

(defn p15-s23-stage2-module-map-reference-index [caller syntax definition]
  ;; Index actual C5 enumeration, not source evaluation order or name counts.
  ;; Scope/resolution/binding authority remains the original verified C5 rows.
  (let [refs (get-in caller [:request :references]) rows (atom [])
        module {:p15-s23-stage2-map-order (:map-order caller)
                :p15-s23-sh07-enclosing-function (:name definition)}
        fail (fn [reason] (p15-s23-stage2-module-fail! reason {:function (:name definition)}))
        emit! (fn [symbol position path] (swap! rows conj {:symbol symbol :position position :path path}))]
    (letfn [(walk [actual seed path position]
              (cond
                (symbol? actual)
                (do (when-not (= actual seed) (fail :map-reference-value-mismatch)) (emit! actual position nil))
                (seq? actual)
                (let [op (first actual)]
                  (when-not (and (seq? seed) (= (count actual) (count seed)) (= op (first seed)) (symbol? op))
                    (fail :map-reference-call-shape))
                  (when (contains? '#{def defn fn defconst match try syntax-quote} op)
                    (fail :unsupported-map-reference-form))
                  (emit! op :operator path)
                  (cond
                    (= 'quote op) (when-not (= 2 (count actual)) (fail :map-reference-quote-shape))
                    (contains? '#{let loop} op)
                    (let [bindings (second actual) target (second seed)]
                      (when-not (and (vector? bindings) (even? (count bindings)) (= (count bindings) (count target))
                                     (every? symbol? (take-nth 2 bindings))
                                     (= (vec (take-nth 2 bindings)) (vec (take-nth 2 target))))
                        (fail :unsupported-map-reference-bindings))
                      (doseq [slot (range 1 (count bindings) 2)]
                        (walk (get bindings slot) (get target slot) (when path (conj path 1 slot)) :expression))
                      (doseq [slot (range 2 (count actual))]
                        (walk (nth actual slot) (nth seed slot) (when path (conj path slot)) :expression)))
                    :else (doseq [slot (range 1 (count actual))]
                            (walk (nth actual slot) (nth seed slot) (when path (conj path slot)) position))))
                (map? actual)
                (let [entries (when (map? seed) (p15-s23-stage2-module-map-entries module seed path))
                      host-keys (mapv second entries)
                      slots (into {} (map (fn [[ordinal key _]] [key ordinal]) entries))]
                  (when-not (and (map? seed) (= (count actual) (count seed))
                                 (every? #(or (keyword? %) (string? %) (symbol? %)
                                              (p15-s23-stage2-expression-map-key? %))
                                          (keys actual))
                                 (= (set (keys actual)) (set host-keys))) (fail :map-reference-key-bijection))
                  ;; Match the reference issuer's enumeration, then map its
                  ;; ordinals back to the *source* paths. A metadata-free C5
                  ;; projection enumerates materialized values for references.
                  ;; This index cannot supply execution order.
                  (let [source? (some? (uniform.reader/ordered-occurrences actual))
                        reference-keys (if source? host-keys (keys actual))]
                    (doseq [key reference-keys]
                      (let [slot (get slots key)]
                        (walk key key (when path (conj path (* 2 slot))) :expression)
                        (walk (get actual key) (get seed key)
                              (when path (conj path (inc (* 2 slot)))) :expression)))))
                (vector? actual)
                (do (when-not (and (vector? seed) (= (count actual) (count seed))) (fail :map-reference-vector-shape))
                    (doseq [slot (range (count actual))]
                      (walk (get actual slot) (get seed slot) (when path (conj path slot)) position)))
                (set? actual)
                (let [actual-items (uniform.reader/ordered-occurrences actual)
                      seed-items (when (set? seed) (stage2-module-set-items module seed path))]
                  (when-not (and (set? seed) (= actual seed)
                                 (or (nil? actual-items)
                                     (and (vector? actual-items)
                                          (= (mapv :ordinal actual-items)
                                             (vec (range (count actual-items))))
                                          (every? #(= :set-item (:role %)) actual-items)
                                          (= (mapv :value actual-items) seed-items))))
                    (fail :map-reference-set-shape))
                  ;; Imports here were already rejected by the inherited Set fence.
                  (doseq [item (if actual-items seed-items actual)]
                    (walk item item nil position)))
                (not= actual seed) (fail :map-reference-value-mismatch)))]
      (let [form (:form syntax) function (when (seq? form) (nth form 2 nil)) params (:params definition)
            owned (filterv #(= (:span syntax) (p15-s23-stage2-reference-owner-span (second %)))
                           (mapv vector (range 1 (inc (count refs))) refs))]
        (when-not (and (seq? form) (= 'def (first form)) (= 3 (count form)) (= (:name definition) (second form))
                       (seq? function) (= 'fn (first function)) (= params (second function))
                       (vector? params) (every? symbol? params) (= (count (:body definition)) (- (count function) 2)))
          (fail :unsupported-map-reference-header))
        (emit! 'def :operator nil) (emit! 'fn :operator nil)
        (doseq [[slot actual seed] (map vector (range) (drop 2 function) (:body definition))]
          (walk actual seed [slot] :expression))
        (when-not (= (count owned) (count @rows)) (fail :map-reference-owner-census))
        (doseq [[[ordinal reference] row] (map vector owned @rows)]
          (let [symbol (:symbol row) position (:position row)]
            (when-not (and (= symbol (:symbol reference)) (= position (:position reference))
                           (= (some-> (namespace symbol) clojure.core/symbol) (:qualifier reference))
                           (= (clojure.core/symbol (name symbol)) (:name reference))
                           (= (sh06-resolution-semantic-span (:span syntax) ordinal) (:semantic-span reference))
                           (= (:syntax-id reference) (reader-canonical-hash
                              {:domain :uniform/sh06-reference-syntax-v1 :owner-syntax-id (:syntax/id syntax)
                               :ordinal ordinal :symbol symbol :position position})))
              (fail :map-reference-occurrence-mismatch))))
        (let [selected (filterv #(and (= :operator (:position (second %))) (namespace (:symbol (second %))))
                                (mapv vector owned @rows))
              index (into {} (map (fn [[[ _ reference] row]] [(:path row) reference])) selected)]
          (when-not (and (= (count selected) (count index)) (every? vector? (keys index)))
            (fail :map-reference-path-bijection))
          index)))))

(defn p15-s23-stage2-seed-compile-collection [emitter module locals form]
  (let [rules (:collection-rules emitter) path (:p15-s23-sh07-callsite-path module [])
        child-module (fn [slot] (if (contains? module :p15-s23-stage2-map-order)
                                  (assoc module :p15-s23-sh07-callsite-path (conj path slot)) module))]
    (cond
      (vector? form)
      {:op (get-in rules [:vector :op] :vector-literal)
       :items (mapv (fn [index item]
                      (p15-s23-stage2-seed-compile-expr emitter
                       (if (contains? module :p15-s23-stage2-module-routes)
                         (assoc module :p15-s23-sh07-callsite-path (conj path index)) module)
                       locals item)) (range (count form)) form)}
      (map? form)
      {:op (get-in rules [:map :op] :map-literal)
       :entries (mapv (fn [[index k v]]
                        {:key (p15-s23-stage2-seed-compile-expr emitter (child-module (* 2 index)) locals k)
                         :value (p15-s23-stage2-seed-compile-expr emitter (child-module (inc (* 2 index))) locals v)})
                      (p15-s23-stage2-module-map-entries module form path))}
      (set? form)
      (let [items (stage2-module-set-items module form path)]
        {:op (get-in rules [:set :op] :set-literal)
         :items (mapv (fn [index item] (p15-s23-stage2-seed-compile-expr emitter (child-module index) locals item))
                      (range) items)})
      :else {:op (get-in rules [:literal :op] :literal) :value form})))
