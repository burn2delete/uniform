(ns uniform.macro-expansion.collection
  (:require [uniform.reader :as reader]
            [uniform.digest :as digest]))

(def occurrence-stream-key :uniform.macro-expansion/ordered-occurrence-stream)
(def expansion-records-key :uniform.macro-expansion/expansion-records)
(def macro-argument-occurrences-key :uniform.macro-expansion/argument-occurrences)
(def occurrence-key :uniform.reader/ordered-occurrences)
(def node-id-key :uniform.macro-expansion/node-id)
(def collection-duplicate-diagnostic-extension
  {:id "C4-COLLECTION-DUPLICATE"
   :extension :uniform.macro-expansion/ordered-collection-diagnostic-v0.1
   :owner 'uniform.macro-expansion.collection
   :phase :post-expansion-ordered-collection-validation
   :legacy-c4-catalog-change? false
   :required-data [:rule :container-kind :first-value :repeated-value
                   :first-path :repeated-path :first-form-id :repeated-form-id
                   :first-span :repeated-span :first-origin-chain
                   :repeated-origin-chain :callsite-span :callsite-spans]
   :rules #{:S00-static-literal :D16-quoted-datum}})
(def ^:private stable-id-sha256 digest/sha256-hex)

(defn- stable-pr-str [value]
  (binding [*print-meta* false *print-readably* true *print-length* nil *print-level* nil
            *print-namespace-maps* false *print-dup* false]
    (pr-str value)))

(defn ordered-occurrences [form] (reader/ordered-occurrences form))

(defn- kind-of [form]
  (cond (seq? form) :list (vector? form) :vector (map? form) :map (set? form) :set :else nil))

(defn- role-of [kind ordinal]
  (case kind :list (if (zero? ordinal) :operator :operand)
        :vector :vector-item :map (if (even? ordinal) :map-key :map-value)
        :set :set-item :operand))

(defn node-id [form fallback]
  (or (get (meta form) node-id-key) (get (meta form) :uniform.reader/form-id) fallback))

(defn children [form parent-id span origin fail!]
  (let [kind (kind-of form)]
    (when kind
      (or (ordered-occurrences form)
          (if (#{:map :set} kind)
            (fail! "C4-TRACE" "ordered Map/Set occurrence data is missing"
                   {:syntax-id parent-id :form-kind kind :source-span span :origin origin})
            (mapv (fn [ordinal value]
                    {:occurrence-id [parent-id ordinal] :ordinal ordinal
                     :form-id [parent-id :source-child ordinal]
                     :child-form-id [parent-id :source-child ordinal]
                     :role (role-of kind ordinal) :value value :span span :origin origin})
                  (range) form))))))

(defn attach-occurrences [form edges]
  (if (instance? clojure.lang.IObj form)
    (with-meta form (assoc (or (meta form) {}) occurrence-key (vec edges))) form))

(defn attach-node-id [form id]
  (if (and (kind-of form) (instance? clojure.lang.IObj form))
    (with-meta form (assoc (or (meta form) {}) node-id-key id)) form))

(defn materialize [kind edges]
  (let [values (mapv :value edges)
        form (case kind :list (apply list values) :vector values
               :map (reduce (fn [m [k v]] (assoc m k v)) {} (partition 2 values))
               :set (into #{} values))]
    (attach-occurrences form edges)))

(defn generated-node-id [parent-id ordinal source-form-id expansion-path]
  (str "sha256:" (stable-id-sha256
                   (stable-pr-str [:uniform-generated-node/v1 parent-id ordinal source-form-id
                                   (peek expansion-path)]))))

(defn expansion-id [parent-expansion-id source-form-id macro-identity macro-version]
  (str "sha256:" (stable-id-sha256
                   (stable-pr-str [:uniform-expansion/v1 parent-expansion-id source-form-id
                                   macro-identity macro-version]))))

(defn literal-kind [value]
  (or (kind-of value)
      (cond (nil? value) :nil (boolean? value) :boolean (keyword? value) :keyword
            (symbol? value) :symbol (string? value) :string (char? value) :character
            (number? value) :number :else :tagged-literal)))

(defn rekey-subtree [form parent-id span origin path direct fail!]
  (let [kind (kind-of form)]
    (if-not kind
      form
      (let [edges (children form parent-id span origin fail!)
            rewritten
            (mapv (fn [ordinal edge]
                    (let [source-id (or (:source-form-id edge) (:form-id edge))
                          child-id (if direct
                                     (generated-node-id parent-id ordinal source-id path)
                                     (or (:form-id edge)
                                         (generated-node-id parent-id ordinal source-id path)))
                          child-origin (or (:origin edge) origin)
                          value (rekey-subtree (:value edge) child-id (:span edge)
                                               child-origin path direct fail!)]
                      (assoc edge :ordinal ordinal :occurrence-id [parent-id ordinal]
                             :expanded-node-id child-id :child-form-id child-id
                             :source-form-id source-id :direct-expansion-id direct
                             :expansion-path (vec path) :origin child-origin
                             :origins (or (:origins edge) (when child-origin [child-origin]))
                             :value value)))
                  (range) edges)]
        (attach-node-id (materialize kind rewritten) parent-id)))))

(defn static-e0-key [value]
  (cond (nil? value) [:nil]
        (and (keyword? value) (nil? (namespace value))) [:keyword (name value)]
        (and (integer? value) (<= -9223372036854775808N value 9223372036854775807N))
        [:i64 (bigint value)]
        (vector? value) (let [keys (mapv static-e0-key value)]
                          (when (every? some? keys) [:vector keys]))
        :else nil))

(defn inert-e0-literal? [value]
  (some? (static-e0-key value)))

(defn- normalize-decimal [coefficient scale]
  (loop [coefficient (bigint coefficient) scale (bigint scale)]
    (if (zero? coefficient)
      [0N 0N]
      (if (zero? (rem coefficient 10N))
        (recur (quot coefficient 10N) (dec scale))
        [coefficient scale]))))

(defn- remove-factor [value factor]
  (loop [value value count 0N]
    (if (zero? (rem value factor))
      (recur (quot value factor) (inc count))
      [value count])))

(defn- exact-number-key [num den]
  (let [value (/ (bigint num) (bigint den))
        [p q] (if (ratio? value)
                [(numerator value) (denominator value)]
                [(bigint value) 1N])
        [q2 twos] (remove-factor q 2N)
        [q3 fives] (remove-factor q2 5N)]
    (if (= q3 1N)
      (let [scale (max twos fives)
            coefficient (*' p
                            (bigint (.pow java.math.BigInteger/TWO (int (- scale twos))))
                            (bigint (.pow (biginteger 5) (int (- scale fives)))))
            [coefficient scale] (normalize-decimal coefficient scale)]
        [:exact-decimal coefficient scale])
      [:exact-rational p q])))

(defn quoted-datum-key
  "D-09 equality key for inert quoted data; ordered syntax is read before sets/maps."
  [value]
  (cond
    (nil? value) [:nil]
    (boolean? value) [:boolean value]
    (integer? value) (exact-number-key value 1)
    (ratio? value) (exact-number-key (numerator value) (denominator value))
    (instance? java.math.BigDecimal value)
    (let [unscaled (.unscaledValue ^java.math.BigDecimal value)
          scale (.scale ^java.math.BigDecimal value)
          [coefficient scale] (normalize-decimal unscaled scale)]
      [:exact-decimal coefficient scale])
    (instance? Float value)
    (let [v (float value)]
      [:float32 (cond (Float/isNaN v) 2143289344
                      (zero? v) 0
                      :else (Float/floatToIntBits v))])
    (number? value)
    (let [v (double value)]
      [:float64 (cond (Double/isNaN v) 9221120237041090560
                      (zero? v) 0
                      :else (Double/doubleToLongBits v))])
    (keyword? value) [:keyword (namespace value) (name value)]
    (symbol? value) [:symbol (namespace value) (name value)]
    (string? value) [:string value]
    (char? value) [:character (int value)]
    ;; Standard tagged literals share the cache codec's scalar vocabulary.
    ;; No Class object is part of a quoted comparison key.
    (instance? java.util.UUID value) [:uuid (str value)]
    (instance? java.util.Date value) [:date (.getTime ^java.util.Date value)]
    (vector? value) [:vector (mapv quoted-datum-key value)]
    (seq? value) [:list (mapv quoted-datum-key value)]
    (map? value)
    (let [edges (or (ordered-occurrences value)
                    (throw (ex-info "quoted Map lacks ordered occurrences" {:id "C4-TRACE"})))]
      [:map (set (map (fn [[key-edge value-edge]]
                        [(quoted-datum-key (:value key-edge))
                         (quoted-datum-key (:value value-edge))])
                      (partition 2 edges)))])
    (set? value)
    (let [edges (or (ordered-occurrences value)
                    (throw (ex-info "quoted Set lacks ordered occurrences" {:id "C4-TRACE"})))]
      [:set (set (map (comp quoted-datum-key :value) edges))])
    :else [:opaque (class value) value]))

(defn quoted-key
  "Public D-09 key for comparing quoted Datum values without host collection collapse."
  [value]
  (quoted-datum-key value))

(defn- edge-origins [edge]
  (vec (or (seq (:origins edge))
           (when-let [origin (:origin edge)] [origin])
           [])))

(defn- duplicate! [kind first-edge repeated-edge fail! rule]
  (let [first-origins (edge-origins first-edge)
        repeated-origins (edge-origins repeated-edge)
        diagnostic-id (if (= rule :legacy-hosted-static)
                        "C2-SET" "C4-COLLECTION-DUPLICATE")
        callsite-spans (->> (concat first-origins repeated-origins)
                            (keep (fn [origin]
                                    (when (:macro origin)
                                      (or (:call-site-span origin) (:from origin)))))
                            distinct vec)]
  (fail! diagnostic-id
           (case [rule kind]
             [:D16-quoted-datum :set] "quoted Datum contains duplicate Set members under D09 equality"
             [:D16-quoted-datum :map] "quoted Datum contains duplicate Map keys under D09 equality"
             [:S00-static-literal :set] "expanded Set contains statically equal literal members"
             [:S00-static-literal :map] "expanded Map contains statically equal literal keys"
             [:legacy-hosted-static :set] "expanded Set repeats a value refused by the legacy hosted literal route"
             "expanded collection contains duplicate entries")
           {:rule rule :container-kind kind :first-value (:value first-edge)
            :equality-law (case rule
                            :S00-static-literal "E0.obs.0.1"
                            :D16-quoted-datum "D09.quoted-datum-equality"
                            :legacy-hosted-static :legacy-hosted-literal-recognizer)
            :repeated-value (:value repeated-edge)
            :first-path (:path first-edge) :repeated-path (:path repeated-edge)
            :first-form-id (:form-id first-edge) :repeated-form-id (:form-id repeated-edge)
            :first-span (:span first-edge) :repeated-span (:span repeated-edge)
            :source-span (:span repeated-edge)
            :token-id (:token-id repeated-edge)
            :form-id (or (:child-form-id repeated-edge) (:form-id repeated-edge))
            :raw (or (:raw repeated-edge) (pr-str (:value repeated-edge)))
            :first-origin (:origin first-edge) :repeated-origin (:origin repeated-edge)
            :first-origin-chain first-origins
            :repeated-origin-chain repeated-origins
            ;; Origin chains are outermost-to-innermost. The direct callsite
            ;; that introduced this duplicate is the final one in that chain.
            :callsite-span (last callsite-spans)
            :callsite-spans callsite-spans
            :related [{:role :first-literal :form-id (:form-id first-edge)
                       :artifact (:form-id first-edge)
                       :occurrence-id (:occurrence-id first-edge)
                       :path (:path first-edge)
                       :span (:span first-edge) :origin (:origin first-edge)
                       :origins first-origins}
                      {:role :repeated-literal :form-id (:form-id repeated-edge)
                       :occurrence-id (:occurrence-id repeated-edge)
                       :path (:path repeated-edge)
                       :span (:span repeated-edge) :origin (:origin repeated-edge)
                       :origins repeated-origins}]
            :facts {:duplicate-value (pr-str (:value repeated-edge))
                    :first-form-id (:form-id first-edge)
                    :duplicate-form-id (:form-id repeated-edge)}})))

(defn validate-quoted-datum! [datum span origin fail!]
  (letfn [(walk [form path form-span form-origin]
            (let [kind (kind-of form)
                  edges (when kind
                          (or (ordered-occurrences form)
                              (if (#{:map :set} kind)
                                (fail! "C4-TRACE" "quoted Map/Set occurrence data is missing"
                                       {:form-kind kind :source-span form-span
                                        :origin form-origin})
                                (mapv (fn [i v] {:ordinal i :value v :span form-span
                                                 :origin form-origin})
                                      (range) form))))]
              (case kind
                (:list :vector)
                (doseq [[i edge] (map-indexed vector edges)]
                  (walk (:value edge) (conj path i) (:span edge) (:origin edge)))
                :map
                (do
                  (when (odd? (count edges))
                    (fail! "C2-MAP" "quoted Map has odd occurrence count"
                           {:source-span form-span :origin form-origin}))
                  (loop [pairs (partition 2 (map-indexed vector edges)) seen []]
                    (when-let [[[ki key-edge] [vi value-edge]] (first pairs)]
                      (walk (:value key-edge) (conj path ki) (:span key-edge) (:origin key-edge))
                      (let [k (quoted-datum-key (:value key-edge))
                            earlier (some #(when (= k (:key %)) %) seen)]
                        (when earlier
                          (duplicate! :map
                                      (assoc (:edge earlier) :path (:path earlier))
                                      (assoc key-edge :path (conj path ki))
                                      fail! :D16-quoted-datum))
                        (walk (:value value-edge) (conj path vi)
                              (:span value-edge) (:origin value-edge))
                        (recur (next pairs)
                               (conj seen {:key k :edge key-edge :path (conj path ki)}))))))
                :set
                (loop [items (seq edges) seen []]
                  (when-let [edge (first items)]
                    (walk (:value edge) (conj path (:ordinal edge))
                          (:span edge) (:origin edge))
                    (let [k (quoted-datum-key (:value edge))
                          earlier (some #(when (= k (:key %)) %) seen)]
                      (when earlier
                        (duplicate! :set
                                    (assoc (:edge earlier) :path (:path earlier))
                                    (assoc edge :path (conj path (:ordinal edge)))
                                    fail! :D16-quoted-datum))
                      (recur (next items)
                             (conj seen {:key k :edge edge
                                         :path (conj path (:ordinal edge))})))))
                nil)))]
    (walk datum [] span origin)
    datum))

(defn- legacy-literal-member?
  "Preserve legacy C2-SET refusals outside the narrow equality rule. Demand
   literal evidence for every occurrence, including values hidden by an
   equal map key. A repeated call, reference or dereference is never proof."
  [value]
  (cond
    (symbol? value) false
    ;; Explicit quotation is inert. Its contents were independently checked
    ;; as Datum by walk before testing this enclosing member.
    (seq? value) (and (= 'quote (first value)) (= 2 (count value)))
    (or (map? value) (set? value) (vector? value))
    (if-some [edges (ordered-occurrences value)]
      (every? #(legacy-literal-member? (:value %)) edges)
      (and (vector? value) (every? legacy-literal-member? value)))
    :else (or (nil? value) (boolean? value) (keyword? value) (string? value)
              (number? value) (char? value)
              (instance? java.util.UUID value) (instance? java.util.Date value))))

(defn- static-set-key [value]
  (if-let [key (static-e0-key value)]
    [key :S00-static-literal]
    (when (legacy-literal-member? value)
      ;; The compatibility reader used host equality on literal members.
      ;; Keep this test disjoint from both E0 and the Map-key judgment.
      [[:legacy-hosted value] :legacy-hosted-static])))

(defn check-static-duplicates! [forms fail!]
  (letfn [(walk [form form-id span origin path]
            (if (and (seq? form) (= 'quote (first form)))
              (when (= 2 (count form))
                (let [quote-edges (or (ordered-occurrences form)
                                      (mapv (fn [i value]
                                              {:ordinal i :value value :span span :origin origin})
                                            (range) form))
                      datum-edge (second quote-edges)]
                  (validate-quoted-datum! (second form) (:span datum-edge)
                                          (:origin datum-edge) fail!)))
              (let [kind (kind-of form)]
                (when kind
                  (let [edges (children form form-id span origin fail!)
                        seen (atom {})]
                    (when (and (= kind :map) (odd? (count edges)))
                      (fail! "C2-MAP" "Map has odd occurrence count"
                             {:syntax-id form-id :source-span span}))
                    (doseq [[ordinal edge] (map-indexed vector edges)]
                      (let [value (:value edge)
                            child-path (conj path ordinal)]
                        (walk value (:expanded-node-id edge) (:span edge) (:origin edge)
                              child-path)
                        (when (or (= kind :set) (and (= kind :map) (even? ordinal)))
                          (let [[key rule] (if (= kind :set)
                                             (static-set-key value)
                                             [(static-e0-key value) :S00-static-literal])
                                edge (assoc edge :path child-path)]
                            (when (and key (get @seen key))
                              (duplicate! kind (get @seen key) edge fail! rule))
                            (when key (swap! seen assoc key edge)))))))))))]
    (doseq [[index form] (map-indexed vector forms)]
      (walk form [:expanded-root index] nil nil []))
    forms))

(defn canonical-syntax-form [form]
  (let [kind (kind-of form)
        content
        (case kind
          :map [:map (mapv (fn [edge] (canonical-syntax-form (:value edge)))
                           (or (ordered-occurrences form)
                               (throw (ex-info "macro Map lacks ordered occurrences" {:id "C4-TRACE"})) ))]
          :set [:set (mapv (fn [edge] (canonical-syntax-form (:value edge)))
                           (or (ordered-occurrences form)
                               (throw (ex-info "macro Set lacks ordered occurrences" {:id "C4-TRACE"})) ))]
          :list [:list (mapv (comp canonical-syntax-form :value)
                             (or (ordered-occurrences form)
                                 (mapv #(hash-map :value %) form)))]
          :vector [:vector (mapv (comp canonical-syntax-form :value)
                                 (or (ordered-occurrences form)
                                     (mapv #(hash-map :value %) form)))]
          (case (literal-kind form)
            :nil [:nil] :boolean [:boolean form]
            :number [:number (str (class form)) (str form)]
            :keyword [:keyword (namespace form) (name form)]
            :symbol [:symbol (namespace form) (name form)]
            :string [:string form] :character [:character (int form)]
            [:opaque (str (class form)) (pr-str form)]))
        metadata (when (instance? clojure.lang.IObj form)
                   (apply dissoc (or (meta form) {})
                          [occurrence-key :uniform.reader/form-id node-id-key :line :column]))]
    (if (seq metadata) [:user-metadata metadata content] content)))

(defn canonical-pr-str [form]
  (stable-pr-str (canonical-syntax-form form)))

(defn- macro-definition-key [macro]
  {:identity (:identity macro) :version (:version macro) :kind (:kind macro)
   :namespace (:macro-namespace macro)
   :fixed-params (canonical-syntax-form (get-in macro [:params :fixed]))
   :rest-param (canonical-syntax-form (get-in macro [:params :rest]))
   :body (canonical-syntax-form (:body macro))
   :build-effects (vec (sort-by str (or (:build-effects macro) #{})))
   :uses-build-effects (vec (sort-by str (or (:uses-build-effects macro) #{})))
   :required-build-capabilities
   (vec (sort-by str (or (:required-build-capabilities macro) #{})))
   :hygiene-policy (:hygiene-policy macro)
   :output-contract (:output-contract macro)
   :allow-unsafe? (true? (:allow-unsafe? macro))
   :omit-generated-origin? (true? (:omit-generated-origin? macro))})

(defn macro-environment-sha256 [registry]
  (let [macros (->> registry vals distinct (sort-by (comp str :identity)) vec)
        by-identity (into {} (map (juxt :identity identity) macros))
        definitions
        (mapv (fn [macro]
                (let [dependencies (sort-by str (:dependencies macro))]
                  (assoc (macro-definition-key macro)
                         :dependencies
                         (mapv (fn [dependency]
                                 (let [dependency-macro
                                       (or (get registry dependency)
                                           (get by-identity dependency))]
                                   [dependency
                                    (when dependency-macro
                                      (str "sha256:" (digest/sha256-hex
                                                       (stable-pr-str
                                                        (macro-definition-key
                                                         dependency-macro)))))]))
                               dependencies))))
              macros)]
    (str "sha256:" (digest/sha256-hex (stable-pr-str definitions)))))

(defn occurrence-stream [expanded-syntax expansion-trace module source-text registry]
  (let [nodes (atom []) roots (mapv :syntax-id expanded-syntax)]
    (letfn [(walk [form id source-id direct path origins span]
              (let [kind (literal-kind form)
                    edges (when (kind-of form) (ordered-occurrences form))
                    position (count @nodes)]
                (swap! nodes conj {:id id :source-form-id source-id :kind kind
                                   :form-tag kind :children []
                                   :direct-expansion-id direct
                                   :expansion-path (vec path) :origins (vec origins)
                                   :span span :literal-value (when-not edges form)})
                (let [child-edges
                      (mapv (fn [ordinal edge]
                              (let [child (:value edge)
                                    child-id (or (:expanded-node-id edge) (:child-form-id edge)
                                                 (:form-id edge)
                                                 (generated-node-id id ordinal nil path))
                                    child-path (or (:expansion-path edge) path)
                                    child-direct (or (:direct-expansion-id edge) direct)
                                    child-origins (or (:origins edge)
                                                      (when-let [o (:origin edge)] [o]) origins)]
                                (walk child child-id (or (:source-form-id edge) (:form-id edge))
                                      child-direct child-path child-origins (:span edge))
                                {:id (or (:occurrence-id edge) [id ordinal])
                                 :occurrence-id (or (:occurrence-id edge) [id ordinal])
                                 :ordinal ordinal
                                 :role (or (:role edge) (role-of kind ordinal))
                                 :child-node-id child-id :child-form-id child-id
                                 :span (:span edge) :origin (:origin edge)
                                 :origins (vec child-origins)
                                 :source-span (:source-span edge)
                                 :substitution-form-id (:substitution-form-id edge)
                                 :substitution-span (:substitution-span edge)
                                 :substitution-origin (:substitution-origin edge)
                                 :source-form-id (or (:source-form-id edge) (:form-id edge))
                                 :direct-expansion-id child-direct
                                 :expansion-path (vec child-path)}))
                            (range) (or edges []))]
                  (swap! nodes update position assoc :children child-edges))))]
      (doseq [syntax expanded-syntax]
        (walk (:form syntax) (:syntax-id syntax)
              (or (:source-form-id syntax) (:syntax-id syntax))
              (:direct-expansion-id syntax) (:expansion-path syntax)
              (:generated-origin syntax) (:span syntax)))
      (let [node-table @nodes
            ;; Visit nodes once in stream order. An expansion that only
            ;; produces another macro call keeps its own empty output vector.
            outputs (when (seq expansion-trace)
                      (reduce (fn [by-expansion {:keys [id direct-expansion-id]}]
                                (if-some [ids (get by-expansion direct-expansion-id)]
                                  (assoc by-expansion direct-expansion-id (conj ids id))
                                  by-expansion))
                              (zipmap (map :expansion-id expansion-trace) (repeat []))
                              node-table))
            ;; Bind the artifact to the effective registry actually used by
            ;; expansion, including definitions that were not invoked.
            env-hash (macro-environment-sha256 registry)
            expansions (mapv (fn [record]
                              (let [expansion-id (:expansion-id record)]
                                (assoc record
                                       :call-site-span (:call-span record)
                                       :macro-environment-sha256 env-hash
                                       :expansion-algorithm :uniform.macro-expansion/v0.1
                                       :output-node-ids (get outputs expansion-id))))
                            expansion-trace)]
        {:schema :uniform.collection-occurrences/v0.1
         :expansion-algorithm :uniform.macro-expansion/v0.1
         :module (:module module)
         :source-sha256 (str "sha256:" (digest/sha256-hex (or source-text "")))
         :macro-environment-sha256 env-hash
         :roots roots :nodes node-table :expansions expansions}))))
