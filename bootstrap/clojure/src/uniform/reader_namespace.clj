(ns uniform.reader-namespace
  "Stage 0 namespace-form syntax, module context and M1 source target policy.

  This bootstrap-hosted leaf validates only the L1 namespace form shape and
  projects already-read clauses into reader context. Its M1 target-policy
  projection consumes reader occurrence evidence but does not claim C2, C6-C10
  or target execution authority."
  (:require [clojure.string :as str]
            [uniform.diagnostics :as diagnostics]
            [uniform.reader-primitives :as reader-primitives]
            [uniform.source-span :as source-span]))

(def ^:private namespace-contract
  {:namespace 'uniform.reader-namespace
   :contract-boundary :stage0-reader-namespace-shape-context-and-source-target-policy
   :public-api
   {'allowed-ns-clauses {:value :fixed-l1-namespace-clause-key-set}
    'ns-form? {:arglists '([form]) :returns :boolean}
    'fail-ns-shape!
    {:arglists '([source-path clause remediation]
                 [source-path clause remediation operations])
     :default-operations-throw :clojure.lang/exception-info
     :interposed-operations-return :operation-defined}
    'validate-ns-syntax!
    {:arglists '([source-path forms] [source-path forms operations])
     :returns :nil}
    'reader-module-context
    {:arglists '([forms] [forms operations])
     :returns :reader-module-context-or-nil}
    'source-target-policy
    {:arglists '([source-path forms])
     :returns :uniform-scalar-select-source-policy-or-throws
     :requires-ordered-reader-occurrences? true
     :does-not-build-checked-core? true}
    'validate-source-target-request!
    {:arglists '([source-path forms requested-target])
     :returns :source-target-policy-or-throws
     :request-cardinality :one}
    'reject-legacy-target-declarations!
    {:arglists '([source-path forms])
     :returns :nil-or-throws
     :plural-targets :rejected-before-default}}
   :artifact-inputs [:already-read-forms :source-path]
   :artifact-outputs [:l1-namespace-shape-diagnostic :reader-module-context]
   :ownership
   {:owns [:stage0-l1-namespace-shape-validation
           :l1-allowed-namespace-clause-keys
           :stage0-reader-module-context-projection
           :namespace-clause-syntax-projection
           :scalar-select-source-target-policy-projection]
    :does-not-own [:source-reading
                   :canonical-c2-reader-authority
                   :l3-namespace-semantic-analysis
                   :general-l3-namespace-policy
                   :bootstrap-orchestration
                   :self-hosted-authority]}
   :dependency-direction
   {:requires ['clojure.string
               'uniform.diagnostics
               'uniform.reader-primitives
               'uniform.source-span]
    :forbids ['uniform.bootstrap]}
   :bootstrap-hosted? true
   :clojure-seed-boundary? true
   :canonical-c2-reader? false
   :l3-semantic-analyzer? false
   :self-hosted? false})

(def allowed-ns-clauses
  #{:profile :profiles :target :targets :requires :imports :exports :effects
    :capabilities :safety :providers :doc :metadata})

(defn- validated-operations
  [operation-name expected operations]
  (when-not (map? operations)
    (throw (ex-info (str operation-name " operations must be a map")
                    {:operation operation-name
                     :expected-keys expected
                     :operations operations})))
  (when-not (= expected (set (keys operations)))
    (throw (ex-info (str operation-name " operations must have exact keys")
                    {:operation operation-name
                     :expected-keys expected
                     :actual-keys (set (keys operations))})))
  (doseq [[key operation] operations]
    (when-not (fn? operation)
      (throw (ex-info (str operation-name " operation must be a function")
                      {:operation operation-name
                       :operation-key key
                       :operation-value operation}))))
  operations)

(defn ns-form?
  [form]
  (and (seq? form) (= 'ns (first form))))

(defn fail-ns-shape!
  ([source-path clause remediation]
   (fail-ns-shape! source-path clause remediation
                   {:source-span source-span/source-span
                    :fail! diagnostics/fail!}))
  ([source-path clause remediation operations]
   (let [{span :source-span fail :fail!}
         (validated-operations 'fail-ns-shape!
                               #{:source-span :fail!}
                               operations)]
     (fail "L1-NS-SHAPE"
           "namespace clause has invalid reader syntax shape"
           {:source-span (span source-path 0)
            :clause clause
            :remediation remediation}))))

(defn validate-ns-syntax!
  ([source-path forms]
   (validate-ns-syntax! source-path forms
                        {:ns-form? ns-form?
                         :allowed-ns-clause? #(contains? allowed-ns-clauses %)
                         :fail-ns-shape! fail-ns-shape!}))
  ([source-path forms operations]
   (let [{namespace-form? :ns-form?
          allowed-clause? :allowed-ns-clause?
          fail-shape! :fail-ns-shape!}
         (validated-operations 'validate-ns-syntax!
                               #{:ns-form? :allowed-ns-clause?
                                 :fail-ns-shape!}
                               operations)]
     (when-let [form (first forms)]
       (when (namespace-form? form)
         (when-not (symbol? (second form))
           (fail-shape! source-path form "Use a symbolic namespace name."))
         (doseq [clause (drop 2 form)]
           (when-not (and (seq? clause) (keyword? (first clause)))
             (fail-shape! source-path clause
                          "Use list clauses such as (:profile :hosted)."))
           (let [key (first clause)
                 args (vec (rest clause))
                 one? (= 1 (count args))
                 value (first args)]
             (when-not (allowed-clause? key)
               (fail-shape! source-path clause
                            "Use one of the L1 allowed namespace clause keys."))
             (case key
               (:profile :target :safety)
               (when-not one?
                 (fail-shape! source-path clause
                              "Use exactly one value in this namespace clause."))
               (:profiles :targets :effects :capabilities)
               (when-not (and one? (set? value))
                 (fail-shape! source-path clause
                              "Use exactly one set value in this namespace clause."))
               (:exports :providers)
               (when-not (and one? (vector? value))
                 (fail-shape! source-path clause
                              "Use exactly one vector value in this namespace clause."))
               (:requires :imports)
               (when-not (and (seq args) (every? vector? args))
                 (fail-shape! source-path clause
                              "Use one or more dependency vector values in this namespace clause."))
               :doc
               (when-not (and one? (string? value))
                 (fail-shape! source-path clause
                              "Use exactly one string value in the doc clause."))
               :metadata
               (when-not (and one? (map? value))
                 (fail-shape! source-path clause
                              "Use exactly one map value in the metadata clause."))))))))))

(defn reader-module-context
  ([forms]
   (reader-module-context forms
                          {:ns-form? ns-form?
                           :form-kind reader-primitives/form-kind}))
  ([forms operations]
   (let [{namespace-form? :ns-form? kind-of :form-kind}
         (validated-operations 'reader-module-context
                               #{:ns-form? :form-kind}
                               operations)
         form (first forms)]
     (when (namespace-form? form)
       (let [source-clauses (vec (drop 2 form))
             clauses (reduce (fn [acc clause]
                               (assoc acc (first clause) (vec (rest clause))))
                             {}
                             source-clauses)
             target-clauses (filterv #(and (seq? %) (= :target (first %)))
                                     source-clauses)
             plural-target-clauses
             (filterv #(and (seq? %) (= :targets (first %))) source-clauses)
             target-declared? (or (seq target-clauses)
                                  (seq plural-target-clauses))
             target-ambiguous? (or (seq plural-target-clauses)
                                   (> (count target-clauses) 1)
                                   (and (= 1 (count target-clauses))
                                        (not= 2 (count (first target-clauses)))))
             target-declarations
             (when (or (seq plural-target-clauses)
                       (> (count target-clauses) 1)
                       (and (seq target-clauses) target-ambiguous?))
               (let [target-pairs
                     (keep-indexed
                      (fn [index clause]
                        (when (and (seq? clause)
                                   (contains? #{:target :targets} (first clause)))
                          [index clause]))
                      source-clauses)
                     parent-occurrences
                     (when (instance? clojure.lang.IObj form)
                       (get (meta form) :uniform.reader/ordered-occurrences))]
                 (mapv
                  (fn [[clause-index clause]]
                    (let [clause-occurrence
                          (when (and (vector? parent-occurrences)
                                     (map? (nth parent-occurrences
                                                (+ clause-index 2) nil)))
                            (nth parent-occurrences (+ clause-index 2)))
                          clause-occurrences
                          (when (instance? clojure.lang.IObj clause)
                            (get (meta clause)
                                 :uniform.reader/ordered-occurrences))
                          value-occurrence
                          (when (and (vector? clause-occurrences)
                                     (map? (nth clause-occurrences 1 nil)))
                            (nth clause-occurrences 1))
                          value (second clause)
                          member-occurrences
                          (when (instance? clojure.lang.IObj value)
                            (get (meta value)
                                 :uniform.reader/ordered-occurrences))]
                      (cond-> {:clause-index clause-index
                               :clause (first clause)
                               :raw-values (vec (rest clause))
                               :value (when (= 2 (count clause))
                                        (second clause))}
                        clause-occurrence
                        (assoc :clause-occurrence clause-occurrence)
                        value-occurrence
                        (assoc :value-occurrence value-occurrence)
                        (vector? member-occurrences)
                        (assoc :member-occurrences member-occurrences))))
                  target-pairs)))]
         (cond->
          {:module (second form)
           :profile (first (get clauses :profile))
           :target (if target-ambiguous?
                     nil
                     (or (first (get clauses :target)) :jvm))
           :effects (or (first (get clauses :effects)) #{})
           :capabilities (or (first (get clauses :capabilities)) #{})
           :safety (first (get clauses :safety))
           :namespace-clause-syntax
           (mapv (fn [clause]
                   {:clause (first clause)
                    :raw-form-kind (kind-of clause)
                    :value-kinds (mapv kind-of (rest clause))})
                 source-clauses)}
           (and (seq plural-target-clauses)
                (= 1 (count plural-target-clauses)))
           (assoc :targets (second (first plural-target-clauses)))
           (and target-declared? target-declarations)
           (assoc :target-declarations target-declarations)))))))

(def ^:private scalar-select-target-order [:js-ts :silicon-i64])

(defn- policy-fail!
  [source-path id message facts]
  (diagnostics/fail!
   id message
   {:source-span (source-span/source-span source-path 0)
    :facts facts
    :remediation "Correct the source declaration and request before compilation."}))

(defn- policy-fail-at!
  [source-path id message facts edge]
  (diagnostics/fail!
   id message
   {:source-span (or (:span edge) (source-span/source-span source-path 0))
    :facts (cond-> facts
             (:origin edge) (assoc :source-origin (:origin edge)))
    :remediation "Correct the source declaration and request before compilation."}))

(defn- namespace-clauses
  [form]
  (when (ns-form? form)
    (vec (drop 2 form))))

(defn- scalar-select-logical-source-path!
  [source-path module]
  (let [components (when (symbol? module)
                     (str/split (str module) #"\." -1))]
    (when-not (= ["convergence" "scalar"] components)
      (policy-fail! source-path "U01-MODULE-ENTRY"
                    "scalar-select module name is outside the fixed single-module resolver"
                    {:module module}))
    (str "src/" (str/join "/" components) ".uform")))

(defn- clauses-with-key
  [clauses key]
  (filterv #(and (seq? %) (= key (first %))) clauses))

(defn- clause-value
  [clause]
  (when (= 2 (count clause))
    (second clause)))

(defn- ordered-occurrences
  [form]
  (when (instance? clojure.lang.IObj form)
    (let [occurrences (get (meta form) :uniform.reader/ordered-occurrences)]
      (when (vector? occurrences) occurrences))))

(defn- clause-value-edge
  [clause]
  (let [edges (ordered-occurrences clause)]
    (when (and (vector? edges) (= 2 (count edges)))
      (second edges))))

(def ^:private reader-form-id-key :uniform.reader/form-id)
(def ^:private reader-occurrences-key :uniform.reader/ordered-occurrences)

(defn- source-form-id
  [form]
  (when (instance? clojure.lang.IObj form)
    (get (meta form) reader-form-id-key)))

(defn- edge-for-child
  [edges child]
  (let [child-id (source-form-id child)]
    (some #(when (= child-id (:child-form-id %)) %) edges)))

(defn- raw-metadata
  [form]
  (if (instance? clojure.lang.IObj form)
    (dissoc (or (meta form) {}) reader-form-id-key reader-occurrences-key)
    {}))

(defn- ordered-list-or-vector-edges
  [source-path form expected-kind]
  (let [edges (ordered-occurrences form)
        form-id (source-form-id form)
        values (when (or (seq? form) (vector? form)) (vec form))]
    (when-not (and (if (= expected-kind :list) (seq? form) (vector? form))
                   (some? form-id)
                   (vector? edges)
                   (= (count values) (count edges)))
      (policy-fail! source-path "U01-FRAGMENT-OCCURRENCES"
                    "scalar-select syntax is missing ordered reader occurrence evidence"
                    {:expected-kind expected-kind
                     :actual-kind (cond (seq? form) :list
                                        (vector? form) :vector
                                        :else :other)}))
    (doseq [[ordinal edge value] (map vector (range) edges values)]
      (when-not (and (map? edge)
                     (= ordinal (:ordinal edge))
                     (= [form-id ordinal] (:occurrence-id edge))
                     (= (if (= expected-kind :list)
                          (if (zero? ordinal) :operator :operand)
                          :vector-item)
                        (:role edge))
                     (= (:child-form-id edge) (:form-id edge))
                     (some? (:child-form-id edge))
                     (= value (:value edge))
                     (map? (:span edge))
                     (map? (:origin edge)))
        (policy-fail-at! source-path "U01-FRAGMENT-OCCURRENCES"
                         "scalar-select child occurrence evidence is malformed"
                         {:ordinal ordinal :expected-parent form-id}
                         edge)))
    edges))

(defn- site-id
  [source-path edge]
  (let [id (:child-form-id edge)]
    (when (nil? id)
      (policy-fail-at! source-path "U01-BINDING-IDENTITY"
                       "binding occurrence has no source-derived identity"
                       {} edge))
    id))

(defn- register-site!
  [source-path seen id edge]
  (when (contains? @seen id)
    (policy-fail-at! source-path "U01-BINDING-IDENTITY"
                     "parameter and local binding identities must be unique"
                     {:duplicate-site id} edge))
  (swap! seen conj id)
  id)

(defn- forbidden-metadata?
  [metadata]
  (or (some #(contains? metadata %)
            [:unsafe :unsafe-island :unsafe-island? :capability :effects])
      (and (contains? metadata :safety)
           (not= :safe (:safety metadata)))))

(defn- validate-binder-metadata!
  [source-path name expected-type parameter? edge]
  (let [metadata (raw-metadata name)]
    (when (forbidden-metadata? metadata)
      (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                       "scalar-select does not admit unsafe or effect metadata"
                       {:metadata-keys (set (keys metadata))} edge))
    (if parameter?
      (when-not (and (= #{:type} (set (keys metadata)))
                     (= expected-type (:type metadata)))
        (policy-fail-at! source-path "U01-ENTRY-ANNOTATION"
                         "parameter type annotation must exactly match the scalar entry signature"
                         {:expected-type expected-type
                          :actual-type (:type metadata)
                          :metadata-keys (set (keys metadata))}
                         edge))
      (when (seq metadata)
        (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                         "local binding annotations are outside scalar-select.0"
                         {:metadata-keys (set (keys metadata))} edge)))))

(defn- identifier-name?
  [name]
  (and (symbol? name)
       (nil? (namespace name))
       (not (contains? #{'if 'let 'true 'false 'nil} name))))

(defn- expression-edges!
  [source-path expression]
  (ordered-list-or-vector-edges source-path expression :list))

(defn- check-scalar-expression!
  [source-path expression environment seen edge]
  (cond
    (true? expression) :Bool
    (false? expression) :Bool
    (integer? expression)
    (let [n (bigint expression)]
      (if (<= -9223372036854775808N n 9223372036854775807N)
        :I64
        (policy-fail-at! source-path "U01-I64-RANGE"
                         "integer literal is outside signed I64 range"
                         {:literal-range :signed-i64} edge)))

    (symbol? expression)
    (let [metadata (raw-metadata expression)]
      (when (seq metadata)
        (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                         "scalar-select local references cannot carry metadata"
                         {:metadata-keys (set (keys metadata))} edge))
      (if-let [binding (get environment expression)]
        (do
          (when-not (some? (:site-id binding))
            (policy-fail-at! source-path "U01-BINDING-IDENTITY"
                             "resolved local has no unique source-derived binder identity"
                             {:name expression} edge))
          (:type binding))
        (policy-fail-at! source-path "U01-BINDING-UNRESOLVED"
                         "scalar-select local reference is not bound in this lexical scope"
                         {:name expression} edge)))

    (seq? expression)
    (let [edges (expression-edges! source-path expression)
          values (mapv :value edges)
          operator (first values)]
      (cond
        (= 'if operator)
        (do
          (when (or (seq (raw-metadata expression))
                    (seq (raw-metadata operator)))
            (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                             "scalar-select control forms cannot carry metadata"
                             {:form-metadata-keys
                              (set (keys (raw-metadata expression)))
                              :operator-metadata-keys
                              (set (keys (raw-metadata operator)))} edge))
          (when-not (= 4 (count values))
            (policy-fail-at! source-path "U01-IF-ARITY"
                             "scalar-select if requires a test and both result arms"
                             {:actual-operand-count (max 0 (dec (count values)))}
                             (first edges)))
          (let [[_ test then else] values
                test-type (check-scalar-expression!
                           source-path test environment seen (second edges))
                _ (when-not (= :Bool test-type)
                    (policy-fail-at! source-path "U01-IF-TEST-TYPE"
                                     "scalar-select if test must have type Bool"
                                     {:actual-type test-type} (second edges)))
                then-type (check-scalar-expression!
                           source-path then environment seen (nth edges 2))
                else-type (check-scalar-expression!
                           source-path else environment seen (nth edges 3))]
            (when-not (= then-type else-type)
              (policy-fail-at! source-path "U01-IF-BRANCH-TYPE"
                               "scalar-select if arms must have the same type"
                               {:then-type then-type :else-type else-type
                                :related-source-origin
                                (:origin (nth edges 3))}
                               (nth edges 2)))
            then-type))

        (= 'let operator)
        (do
          (when (or (seq (raw-metadata expression))
                    (seq (raw-metadata operator)))
            (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                             "scalar-select control forms cannot carry metadata"
                             {:form-metadata-keys
                              (set (keys (raw-metadata expression)))
                              :operator-metadata-keys
                              (set (keys (raw-metadata operator)))} edge))
          (when-not (= 3 (count values))
            (policy-fail-at! source-path "U01-LET-ARITY"
                             "scalar-select let requires one binding vector and one body"
                             {:actual-operand-count (max 0 (dec (count values)))}
                             (first edges)))
          (let [[_ bindings body] values
                _ (when-not (vector? bindings)
                    (policy-fail-at! source-path "U01-LET-BINDINGS"
                                     "scalar-select let bindings must be a vector"
                                     {:actual-kind :non-vector}
                                     (second edges)))
                binding-edges (ordered-list-or-vector-edges
                               source-path bindings :vector)
                binding-values (mapv :value binding-edges)]
            (when (seq (raw-metadata bindings))
              (policy-fail-at! source-path "U01-FRAGMENT-METADATA"
                               "scalar-select binding vectors cannot carry metadata"
                               {:metadata-keys (set (keys (raw-metadata bindings)))}
                               (second edges)))
            (when (odd? (count binding-values))
              (policy-fail-at! source-path "U01-LET-BINDINGS"
                               "scalar-select let requires complete name/value pairs"
                               {:binding-vector-count (count binding-values)}
                               (last binding-edges)))
            (let [extended
                  (loop [index 0 env environment]
                    (if (= index (count binding-values))
                      env
                      (let [name (binding-values index)
                            name-edge (binding-edges index)
                            init (binding-values (inc index))
                            init-edge (binding-edges (inc index))]
                        (when-not (identifier-name? name)
                          (policy-fail-at! source-path "U01-LET-BINDING-NAME"
                                           "scalar-select let binder must be an unqualified, non-reserved symbol"
                                           {:actual-kind (if (symbol? name) :symbol :other)}
                                           name-edge))
                        (register-site! source-path seen
                                        (site-id source-path name-edge)
                                        name-edge)
                        (validate-binder-metadata!
                         source-path name nil false name-edge)
                        (let [binding-type
                              (check-scalar-expression!
                               source-path init env seen init-edge)]
                          (recur (+ index 2)
                                 (assoc env name
                                        {:site-id (:child-form-id name-edge)
                                         :type binding-type}))))))]
              (check-scalar-expression! source-path body extended seen
                                        (nth edges 2)))))

        :else
        (policy-fail-at! source-path "U01-FRAGMENT-OPERATION"
                         "scalar-select expression uses an unsupported operation"
                         {:operation (when (symbol? operator) operator)}
                         (first edges))))

    :else
    (policy-fail-at! source-path "U01-FRAGMENT-EXPRESSION"
                     "scalar-select expression is outside its finite Bool/I64 fragment"
                     {:value-kind (cond (nil? expression) :nil
                                        (number? expression) :number
                                        (keyword? expression) :keyword
                                        (string? expression) :string
                                        (vector? expression) :vector
                                        (map? expression) :map
                                        (set? expression) :set
                                        :else :other)} edge)))

(defn- validate-source-site-identities!
  [source-path forms]
  (let [seen (atom #{})]
    (letfn [(visit [form expected-id edge]
              (let [actual-id (source-form-id form)
                    id (or expected-id actual-id)]
                (when (and expected-id actual-id (not= expected-id actual-id))
                  (policy-fail-at! source-path "U01-FRAGMENT-OCCURRENCES"
                                   "child source identity disagrees with reader occurrence"
                                   {:expected-site expected-id :actual-site actual-id}
                                   edge))
                (when id
                  (when (contains? @seen id)
                    (policy-fail-at! source-path "U01-SITE-IDENTITY"
                                     "source syntax site identity is reused"
                                     {:duplicate-site id} edge))
                  (swap! seen conj id))
                (cond
                  (or (seq? form) (vector? form))
                  (let [kind (if (seq? form) :list :vector)
                        children (ordered-list-or-vector-edges
                                  source-path form kind)]
                    (doseq [child children]
                      (visit (:value child) (:child-form-id child) child)))

                  (set? form)
                  (let [children (ordered-occurrences form)
                        form-id (source-form-id form)]
                    (when-not (and (some? form-id)
                                   (vector? children)
                                   (= form (set (map :value children))))
                      (policy-fail-at! source-path "U01-FRAGMENT-OCCURRENCES"
                                       "scalar-select set syntax is missing ordered source occurrences"
                                       {:expected-kind :set} edge))
                    (doseq [[ordinal child] (map-indexed vector children)]
                      (when-not (and (map? child)
                                     (= ordinal (:ordinal child))
                                     (= [form-id ordinal]
                                        (:occurrence-id child))
                                     (= :set-item (:role child))
                                     (= (:child-form-id child) (:form-id child))
                                     (some? (:child-form-id child))
                                     (= (get-in (meta form)
                                                [reader-form-id-key])
                                        form-id)
                                     (map? (:span child))
                                     (map? (:origin child)))
                        (policy-fail-at! source-path "U01-FRAGMENT-OCCURRENCES"
                                         "set child source occurrence evidence is malformed"
                                         {:ordinal ordinal} child))
                      (visit (:value child) (:child-form-id child) child))))))]
      (doseq [form forms]
        (visit form nil nil))
      @seen)))

(defn- validate-scalar-select-function!
  [source-path form]
  (let [edges (ordered-list-or-vector-edges source-path form :list)
        values (mapv :value edges)]
    (when-not (and (= 4 (count values))
                   (= 'defn (first values))
                   (= 'choose (second values)))
      (policy-fail! source-path "U01-ENTRY-SHAPE"
                    "scalar-select requires exactly one named choose definition with one body expression"
                    {:entry-shape :defn-choose-single-body}))
    (let [[_ _ parameters body] values
          parameter-edges (ordered-list-or-vector-edges
                           source-path parameters :vector)
          parameter-values (mapv :value parameter-edges)
          expected-types ['Bool 'I64 'I64]]
      (when (or (seq (raw-metadata form))
                (seq (raw-metadata (first values)))
                (seq (raw-metadata (second values)))
                (seq (raw-metadata parameters)))
        (let [edge (cond
                     (seq (raw-metadata form)) (first edges)
                     (seq (raw-metadata (first values))) (first edges)
                     (seq (raw-metadata (second values))) (second edges)
                     :else (nth edges 2))]
          (policy-fail-at!
           source-path "U01-FRAGMENT-METADATA"
           "choose declaration and parameter vector cannot carry metadata"
           {:definition-metadata-keys (set (keys (raw-metadata form)))
            :operator-metadata-keys
            (set (keys (raw-metadata (first values))))
            :name-metadata-keys
            (set (keys (raw-metadata (second values))))
            :parameter-vector-metadata-keys
            (set (keys (raw-metadata parameters)))} edge)))
      (when-not (and (= 3 (count parameter-values))
                     (every? identifier-name? parameter-values)
                     (= 3 (count (set parameter-values))))
        (policy-fail! source-path "U01-ENTRY-PARAMETERS"
                      "choose requires three distinct legal parameter names"
                      {:parameter-count (count parameter-values)}))
      (doseq [[parameter expected edge]
              (map vector parameter-values expected-types parameter-edges)]
        (validate-binder-metadata! source-path parameter expected true edge))
      {:body body
       :parameter-values parameter-values
       :parameter-edges parameter-edges
       :body-edge (nth edges 3)
       :entry-edges edges
       :expected-types expected-types})))

(defn- check-scalar-select-function-body!
  [source-path function-info]
  (let [{:keys [body body-edge parameter-values parameter-edges expected-types]}
        function-info
        seen (atom #{})
        environment
        (reduce (fn [env [name type edge]]
                  (let [id (site-id source-path edge)]
                    (register-site! source-path seen id edge)
                    (assoc env name {:site-id id
                                     :type (keyword (clojure.core/name type))})))
                {}
                (map vector parameter-values expected-types parameter-edges))
        result-type (check-scalar-expression! source-path body environment seen
                                              body-edge)]
    (when-not (= :I64 result-type)
      (policy-fail! source-path "U01-ENTRY-RESULT-TYPE"
                    "choose body must have type I64"
                    {:actual-type result-type}))
    {:result-type result-type
     :binding-site-count (count @seen)}))

(defn- occurrence-sequence-valid?
  [form occurrences]
  (and (vector? occurrences)
       (every? true?
               (map-indexed
                (fn [index occurrence]
                  (and (map? occurrence)
                       (= index (:ordinal occurrence))
                       (= :set-item (:role occurrence))
                       (= index (second (:occurrence-id occurrence)))
                       (= (first (:occurrence-id occurrence))
                          (:uniform.reader/form-id (meta form)))
                       (contains? occurrence :value)))
                occurrences))))

(defn- target-members
  [source-path target-form target-edge]
  (when-not (set? target-form)
    (policy-fail! source-path "U01-TARGET-SHAPE"
                  "plural target declaration must contain one set"
                  {:actual-value target-form}))
  (when (seq (raw-metadata target-form))
    (policy-fail-at! source-path "U01-TARGET-METADATA"
                     "source target set cannot carry user metadata"
                     {:metadata-keys (set (keys (raw-metadata target-form)))}
                     target-edge))
  (let [occurrences (ordered-occurrences target-form)]
    (when-not (occurrence-sequence-valid? target-form occurrences)
      (policy-fail! source-path "U01-TARGET-OCCURRENCES"
                    "target set is missing a valid source occurrence record"
                    {:required-evidence :uniform.reader/ordered-occurrences}))
    (let [members (mapv :value occurrences)
          member-set (set members)]
      (when-not (= member-set target-form)
        (policy-fail-at! source-path "U01-TARGET-OCCURRENCES"
                         "target set occurrence record does not match its parsed value"
                         {:parsed-targets target-form
                          :occurrence-targets member-set}
                         (first occurrences)))
      (when-not (= (count members) (count member-set))
        (let [duplicate-index
              (loop [index 0 seen #{}]
                (if (contains? seen (members index))
                  index
                  (recur (inc index) (conj seen (members index)))))]
          (policy-fail-at! source-path "U01-TARGET-DUPLICATE-MEMBER"
                           "target set contains a duplicate source member"
                           {:duplicate-member (members duplicate-index)}
                           (nth occurrences duplicate-index))))
      (doseq [[member edge] (map vector members occurrences)]
        (when-not (keyword? member)
          (policy-fail-at! source-path "U01-TARGET-MEMBER-TYPE"
                           "every source target member must be a keyword"
                           {:actual-member-kind (cond (nil? member) :nil
                                                      (symbol? member) :symbol
                                                      (string? member) :string
                                                      :else :other)}
                           edge))
        (when-not (contains? (set scalar-select-target-order) member)
          (policy-fail-at! source-path "U01-TARGET-SET"
                           "source target member is not supported by scalar-select.0"
                           {:target-member member
                            :supported-targets scalar-select-target-order}
                           edge)))
      members)))

(defn- exactly-one-clause!
  [source-path clauses key id]
  (when-not (= 1 (count clauses))
    (policy-fail! source-path id
                  "source target policy requires exactly one namespace clause"
                  {:clause key :count (count clauses)}))
  (let [value (clause-value (first clauses))]
    (when (nil? value)
      (policy-fail! source-path "U01-POLICY-CLAUSE-SHAPE"
                    "namespace policy clause must contain exactly one value"
                    {:clause key}))
    value))

(defn source-target-policy
  "Validate the exact closed scalar-select source policy from ordered forms.

  This returns a source-policy projection only. It does not produce C6-C10
  evidence, Checked Core, MIR, a target image, or execution authority. Target
  set membership is recovered from the ordered reader's non-coalescing
  occurrence sidecar before relying on the host Set projection."
  [source-path forms]
  (let [ns-form (first forms)
        clauses (namespace-clauses ns-form)]
    (when-not (and (vector? forms)
                   (string? source-path)
                   (str/ends-with? source-path ".uform")
                   (= 2 (count forms))
                   (seq? ns-form)
                   (= 'ns (first ns-form))
                   (every? seq? clauses)
                   (symbol? (second ns-form)))
      (policy-fail! source-path "U01-SOURCE-CLOSURE"
                    "scalar-select source must be one .uform module with one definition"
                    {:top-level-form-count (count forms)}))
    (let [ns-edges (ordered-list-or-vector-edges source-path ns-form :list)
          profiles (clauses-with-key clauses :profile)
          targets (clauses-with-key clauses :targets)
          singular-targets (clauses-with-key clauses :target)]
      (when (or (> (count singular-targets) 1) (> (count targets) 1))
        (policy-fail! source-path "U01-TARGET-DUPLICATE-CLAUSE"
                      "scalar-select target declarations must not be repeated"
                      {:singular-count (count singular-targets)
                       :plural-count (count targets)}))
      (when (seq singular-targets)
        (policy-fail! source-path "U01-TARGET-CONFLICT"
                      "scalar-select requires a plural target declaration and forbids a singular target clause"
                      {:singular-count (count singular-targets)
                       :plural-count (count targets)}))
      (let [profile (exactly-one-clause! source-path profiles :profile
                                         "U01-PROFILE")]
      (when-not (= :core profile)
        (policy-fail! source-path "U01-PROFILE"
                      "scalar-select requires the P2 :core source profile"
                      {:profile profile :expected :core}))
      (when-not (= 1 (count targets))
        (policy-fail! source-path "U01-TARGET-MISSING"
                      "scalar-select requires one plural target declaration"
                      {:plural-count (count targets)}))
      (let [declared (exactly-one-clause! source-path targets :targets
                                          "U01-TARGET-SHAPE")
            members (target-members source-path declared
                                    (clause-value-edge (first targets)))
            effects-clauses (clauses-with-key clauses :effects)
            capability-clauses (clauses-with-key clauses :capabilities)
            effects (exactly-one-clause! source-path effects-clauses :effects
                                         "U01-EFFECTS")
            capabilities (exactly-one-clause!
                          source-path capability-clauses :capabilities
                          "U01-CAPABILITIES")
            safety (exactly-one-clause!
                    source-path (clauses-with-key clauses :safety) :safety
                    "U01-SAFETY")
            exports (exactly-one-clause!
                     source-path (clauses-with-key clauses :exports) :exports
                     "U01-EXPORTS")
            _ (when-not (= scalar-select-target-order (vec (sort members)))
                (policy-fail-at!
                 source-path "U01-TARGET-SET"
                 "scalar-select requires exactly the js-ts and silicon-i64 target members"
                 {:members members :expected scalar-select-target-order}
                 (first (ordered-occurrences declared))))
            allowed-clauses #{:profile :targets :effects :capabilities
                              :safety :exports}
            _ (when-not (= allowed-clauses (set (map first clauses)))
                (policy-fail! source-path "U01-MODULE-CLOSED"
                              "scalar-select module contains an unsupported namespace clause"
                              {:allowed-clauses allowed-clauses
                               :actual-clauses (set (map first clauses))}))
            _ (when-not (and (= #{} effects) (= #{} capabilities)
                             (set? effects) (set? capabilities)
                             (= :safe safety))
                (policy-fail! source-path "U01-MODULE-SAFETY"
                              "scalar-select requires safe source with empty effects and capabilities"
                              {:effects effects :capabilities capabilities
                               :safety safety}))
            _ (when-not (and (vector? exports)
                             (= 1 (count exports))
                             (= 'choose (first exports))
                             (= 'convergence.scalar (second ns-form)))
                (policy-fail! source-path "U01-MODULE-ENTRY"
                              "scalar-select requires module convergence.scalar exporting only choose"
                              {:module (second ns-form) :exports exports}))
            logical-source-path
            (scalar-select-logical-source-path!
             source-path (second ns-form))
            _ (when (some #(seq (raw-metadata %)) clauses)
                (let [clause (first (filter #(seq (raw-metadata %)) clauses))]
                  (policy-fail-at!
                   source-path "U01-MODULE-METADATA"
                   "namespace clauses cannot carry user metadata"
                   {:metadata :unsupported}
                   (edge-for-child ns-edges clause))))
            _ (when (or (seq (raw-metadata effects))
                        (seq (raw-metadata capabilities)))
                (let [edge (if (seq (raw-metadata effects))
                             (clause-value-edge (first effects-clauses))
                             (clause-value-edge (first capability-clauses)))]
                  (policy-fail-at! source-path "U01-MODULE-METADATA"
                                   "effect and capability sets cannot carry user metadata"
                                   {:metadata :unsupported} edge)))
            _ (when (or (seq (raw-metadata exports))
                        (some #(seq (raw-metadata %)) exports))
                (policy-fail-at!
                 source-path "U01-FRAGMENT-METADATA"
                 "export vector and export name cannot carry metadata"
                 {:export-metadata :unsupported}
                 (clause-value-edge (first (clauses-with-key clauses :exports)))))
            _ (when (or (seq (raw-metadata ns-form))
                        (seq (raw-metadata (second ns-form))))
                (policy-fail-at!
                 source-path "U01-FRAGMENT-METADATA"
                 "module declaration and module name cannot carry metadata"
                 {:module-metadata-keys (set (keys (raw-metadata ns-form)))
                  :name-metadata-keys
                  (set (keys (raw-metadata (second ns-form))))}
                 (if (seq (raw-metadata ns-form))
                   (first ns-edges)
                   (second ns-edges))))
            function-info (validate-scalar-select-function!
                           source-path (second forms))
            _ (validate-source-site-identities! source-path forms)
            _ (check-scalar-select-function-body! source-path function-info)]
        {:module (second ns-form)
         :edition :uniform.foundation.0
         :package "convergence"
         :version "0.1.0"
         :phase :run
         :source-path logical-source-path
         :profile :core
         :fragment :scalar-select.0
         :declared-targets scalar-select-target-order
         :effects #{}
         :capabilities #{}
         :safety :safe})))))

(defn validate-source-target-request!
  "Return the normalized policy after checking one independent target request."
  [source-path forms requested-target]
  (let [policy (source-target-policy source-path forms)]
    (when-not (keyword? requested-target)
      (policy-fail! source-path "U01-TARGET-REQUEST"
                    "target request must name one canonical target"
                    {:requested-target requested-target}))
    (when-not (some #{requested-target} scalar-select-target-order)
      (policy-fail! source-path "U01-TARGET-REQUEST-UNSUPPORTED"
                    "target request is outside scalar-select.0 support"
                    {:requested-target requested-target
                     :supported-targets scalar-select-target-order}))
    (when-not (some #{requested-target} (:declared-targets policy))
      (policy-fail! source-path "U01-TARGET-OUT-OF-SET"
                    "requested target is absent from the source declaration"
                    {:requested-target requested-target
                     :declared-targets (:declared-targets policy)}))
    policy))

(defn reject-legacy-target-declarations!
  "Reject plural or contradictory target syntax before legacy defaulting.

  Existing singular-target callers and the historical no-target :jvm default
  remain valid. A plural set is admitted only through the source-target policy
  entrypoint above, which returns no downstream compiler product."
  [source-path forms]
  (when-let [clauses (namespace-clauses (first forms))]
    (let [singular (clauses-with-key clauses :target)
          plural (clauses-with-key clauses :targets)]
      (when (> (count singular) 1)
        (policy-fail! source-path "U01-TARGET-DUPLICATE-CLAUSE"
                      "legacy source has duplicate singular target declarations"
                      {:singular-count (count singular)}))
      (when (> (count plural) 1)
        (policy-fail! source-path "U01-TARGET-DUPLICATE-CLAUSE"
                      "source has duplicate plural target declarations"
                      {:plural-count (count plural)}))
      (when (and (seq singular) (seq plural))
        (policy-fail! source-path "U01-TARGET-CONFLICT"
                      "source cannot declare both singular and plural targets"
                      {:singular-count (count singular)
                       :plural-count (count plural)}))
      (when (seq plural)
        (policy-fail! source-path "U01-TARGET-LEGACY-PLURAL"
                      "plural target declarations require the target-policy admission entrypoint"
                      {:plural-count (count plural)}))))
  nil)
