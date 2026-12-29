(ns uniform.reader-namespace-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.reader-namespace :as reader-namespace]))

(defn- diagnostic-data
  [f]
  (try
    (f)
    nil
    (catch clojure.lang.ExceptionInfo ex
      (ex-data ex))))

(deftest every-allowed-namespace-clause-shape-is-accepted
  (let [form
        '(ns accepted.module
           (:profile :hosted)
           (:profiles #{:hosted :core})
           (:target :jvm)
           (:targets #{:jvm :native})
           (:requires [shared.core :as shared] [other.core :as other])
           (:imports [java.time Instant] [java.util UUID])
           (:exports [main start])
           (:effects #{:io/write})
           (:capabilities #{:io/stdout})
           (:safety :safe)
           (:providers [clock console])
           (:doc "accepted")
           (:metadata {:owner :reader}))]
    (is (= reader-namespace/allowed-ns-clauses
           (set (map first (drop 2 form)))))
    (is (nil? (reader-namespace/validate-ns-syntax! "accepted.uform"
                                                   [form])))))

(deftest malformed-namespace-shapes-have-exact-l1-payloads
  (let [path "bad.uform"
        cases
        [{:name :name
          :form '(ns :not-a-symbol (:profile :hosted))
          :clause '(ns :not-a-symbol (:profile :hosted))
          :remediation "Use a symbolic namespace name."}
         {:name :clause
          :form '(ns bad.module [:profile :hosted])
          :clause [:profile :hosted]
          :remediation "Use list clauses such as (:profile :hosted)."}
         {:name :unknown
          :form '(ns bad.module (:unknown :value))
          :clause '(:unknown :value)
          :remediation "Use one of the L1 allowed namespace clause keys."}
         {:name :single-cardinality
          :form '(ns bad.module (:profile :hosted :core))
          :clause '(:profile :hosted :core)
          :remediation "Use exactly one value in this namespace clause."}
         {:name :set-type
          :form '(ns bad.module (:effects [:io/write]))
          :clause '(:effects [:io/write])
          :remediation "Use exactly one set value in this namespace clause."}
         {:name :vector-type
          :form '(ns bad.module (:exports #{main}))
          :clause '(:exports #{main})
          :remediation "Use exactly one vector value in this namespace clause."}
         {:name :dependency-cardinality
          :form '(ns bad.module (:requires))
          :clause '(:requires)
          :remediation "Use one or more dependency vector values in this namespace clause."}
         {:name :dependency-type
          :form '(ns bad.module (:imports java.time.Instant))
          :clause '(:imports java.time.Instant)
          :remediation "Use one or more dependency vector values in this namespace clause."}
         {:name :doc-type
          :form '(ns bad.module (:doc :not-a-string))
          :clause '(:doc :not-a-string)
          :remediation "Use exactly one string value in the doc clause."}
         {:name :metadata-type
          :form '(ns bad.module (:metadata [:not-a-map]))
          :clause '(:metadata [:not-a-map])
          :remediation "Use exactly one map value in the metadata clause."}]]
    (doseq [{:keys [name form clause remediation]} cases]
      (let [data (diagnostic-data
                  #(reader-namespace/validate-ns-syntax! path [form]))]
        (is (= "L1-NS-SHAPE" (:id data)) (str name))
        (is (= "namespace clause has invalid reader syntax shape"
               (:message data))
            (str name))
        (is (= :stage0 (:bootstrap-stage data)) (str name))
        (is (= {:source path :form-index 0} (:source-span data)) (str name))
        (is (= clause (:clause data)) (str name))
        (is (= remediation (:remediation data)) (str name))))))

(deftest nil-and-non-namespace-inputs-are-no-ops
  (doseq [forms [nil [] [nil] ['(def value 1)] [["not" "a" "list"]]]]
    (is (nil? (reader-namespace/validate-ns-syntax! "input.uform" forms))
        (pr-str forms))
    (is (nil? (reader-namespace/reader-module-context forms))
        (pr-str forms)))
  (doseq [[form expected] [[nil false]
                           [[] false]
                           ['(def value 1) false]
                           ['(ns sample) true]]]
    (is (= expected (reader-namespace/ns-form? form)) (pr-str form))))

(deftest context-defaults-duplicates-and-syntax-order-are-preserved
  (let [minimal (reader-namespace/reader-module-context ['(ns minimal)])
        duplicate-form
        '(ns duplicate.module
           (:profile :core)
           (:effects #{:state/read})
           (:profile :hosted)
           (:target :native)
           (:effects #{:io/write})
           (:capabilities #{:io/stdout})
           (:safety :safe))
        duplicate (reader-namespace/reader-module-context [duplicate-form])]
    (is (= {:module 'minimal
            :profile nil
            :target :jvm
            :effects #{}
            :capabilities #{}
            :safety nil
            :namespace-clause-syntax []}
           minimal))
    (testing "L1 permits duplicates while context projection remains last-wins"
      (is (nil? (reader-namespace/validate-ns-syntax!
                 "duplicate.uform" [duplicate-form])))
      (is (= :hosted (:profile duplicate)))
      (is (= :native (:target duplicate)))
      (is (= #{:io/write} (:effects duplicate)))
      (is (= #{:io/stdout} (:capabilities duplicate)))
      (is (= :safe (:safety duplicate))))
    (is (= [:profile :effects :profile :target :effects :capabilities :safety]
           (mapv :clause (:namespace-clause-syntax duplicate))))
    (is (= [:list :list :list :list :list :list :list]
           (mapv :raw-form-kind (:namespace-clause-syntax duplicate))))
    (is (= [[:keyword] [:set] [:keyword] [:keyword] [:set] [:set] [:keyword]]
           (mapv :value-kinds (:namespace-clause-syntax duplicate))))))

(defn- with-ordered-values
  [form form-id values]
  (with-meta form
    (assoc (meta form)
           :uniform.reader/form-id form-id
           :uniform.reader/ordered-occurrences
           (mapv (fn [ordinal value]
                   {:occurrence-id [form-id ordinal]
                    :ordinal ordinal
                    :form-id (str form-id "/" ordinal)
                    :child-form-id (str form-id "/" ordinal)
                    :value value
                    :role :set-item})
                 (range) values))))

(defn- scalar-select-forms
  ([] (scalar-select-forms [:js-ts :silicon-i64]))
  ([target-occurrences]
   (let [target-set (with-ordered-values (set target-occurrences) "targets"
                                        target-occurrences)
         namespace-form
         (list 'ns 'convergence.scalar
               (list :profile :core)
               (list :targets target-set)
               (list :effects #{})
               (list :capabilities #{})
               (list :safety :safe)
               (list :exports '[choose]))
         parameters [(with-meta 'flag {:type 'Bool})
                     (with-meta 'left {:type 'I64})
                     (with-meta 'right {:type 'I64})]
         definition (list 'defn 'choose parameters
                          (list 'let ['chosen
                                      (list 'if 'flag 'left 'right)]
                                'chosen))]
     [namespace-form definition])))

(defn- scalar-select-body-forms
  [body]
  (let [[namespace-form definition] (scalar-select-forms)
        parameters (nth definition 2)]
    [namespace-form (list 'defn 'choose parameters body)]))

(defn- attach-source-occurrences
  [forms]
  (let [next-id (atom 0)]
    (letfn [(fresh-id []
              (let [n (swap! next-id inc)]
                (keyword (str "test-form-" n))))
            (attach [form]
              (let [id (fresh-id)]
                (cond
                  (seq? form)
                  (let [children (mapv attach form)
                        value (apply list (map first children))
                        edges (mapv (fn [ordinal [child child-id]]
                                      {:occurrence-id [id ordinal]
                                       :ordinal ordinal
                                       :form-id child-id
                                       :child-form-id child-id
                                       :role (if (zero? ordinal) :operator :operand)
                                       :value child
                                       :span {:source "synthetic.uform"
                                              :form-index ordinal}
                                       :origin {:kind :test-source
                                                :form-id child-id}})
                                    (range) children)]
                    [(with-meta value
                       (assoc (dissoc (or (meta form) {}) :line :column :file)
                              :uniform.reader/form-id id
                              :uniform.reader/ordered-occurrences edges))
                     id])

                  (vector? form)
                  (let [children (mapv attach form)
                        value (mapv first children)
                        edges (mapv (fn [ordinal [child child-id]]
                                      {:occurrence-id [id ordinal]
                                       :ordinal ordinal
                                       :form-id child-id
                                       :child-form-id child-id
                                       :role :vector-item
                                       :value child
                                       :span {:source "synthetic.uform"
                                              :form-index ordinal}
                                       :origin {:kind :test-source
                                                :form-id child-id}})
                                    (range) children)]
                    [(with-meta value
                       (assoc (dissoc (or (meta form) {}) :line :column :file)
                              :uniform.reader/form-id id
                              :uniform.reader/ordered-occurrences edges))
                     id])

                  (set? form)
                  (let [source-values
                        (or (some-> (meta form)
                                    :uniform.reader/ordered-occurrences
                                    (->> (mapv :value)))
                            (vec (sort-by pr-str form)))
                        children (mapv attach source-values)
                        value (set (map first children))
                        edges (mapv (fn [ordinal [child child-id]]
                                      {:occurrence-id [id ordinal]
                                       :ordinal ordinal
                                       :form-id child-id
                                       :child-form-id child-id
                                       :role :set-item
                                       :value child
                                       :span {:source "synthetic.uform"
                                              :form-index ordinal}
                                       :origin {:kind :test-source
                                                :form-id child-id}})
                                    (range) children)]
                    [(with-meta value
                       (assoc (dissoc (or (meta form) {}) :line :column :file)
                              :uniform.reader/form-id id
                              :uniform.reader/ordered-occurrences edges))
                     id])

                  (instance? clojure.lang.IObj form)
                  [(with-meta form
                     (assoc (dissoc (or (meta form) {}) :line :column :file)
                            :uniform.reader/form-id id))
                   id]

                  :else [form id])))]
      (mapv (comp first attach) forms))))

(deftest reader-module-context-preserves-plural-and-ambiguous-target-clauses
  (let [plural
        (first
         (attach-source-occurrences
          [(list 'ns 'convergence.scalar
                 (list :profile :core)
                 (list :targets #{:js-ts :silicon-i64}))]))
        plural-context (reader-namespace/reader-module-context [plural])
        contradictory
        (first
         (attach-source-occurrences
          [(list 'ns 'convergence.scalar
                 (list :profile :core)
                 (list :target :js-ts)
                 (list :targets #{:jvm}))]))
        contradictory-context
        (reader-namespace/reader-module-context [contradictory])
        repeated
        (first
         (attach-source-occurrences
          [(list 'ns 'legacy.module
                 (list :target :jvm)
                 (list :target :native))]))
        repeated-context (reader-namespace/reader-module-context [repeated])]
    (testing "a plural declaration remains unselected"
      (is (nil? (:target plural-context)))
      (is (= #{:js-ts :silicon-i64} (:targets plural-context)))
      (is (= [:targets] (mapv :clause (:target-declarations plural-context))))
      (is (= #{:js-ts :silicon-i64}
             (get-in plural-context [:target-declarations 0 :value])))
      (is (some? (get-in plural-context
                         [:target-declarations 0 :clause-occurrence
                          :occurrence-id])))
      (is (= 2 (count (get-in plural-context
                              [:target-declarations 0 :member-occurrences])))))
    (testing "contradictory singular and plural syntax retains both occurrences"
      (is (nil? (:target contradictory-context)))
      (is (= #{:jvm} (:targets contradictory-context)))
      (is (= [:target :targets]
             (mapv :clause (:target-declarations contradictory-context))))
      (is (= [:js-ts #{:jvm}]
             (mapv :value (:target-declarations contradictory-context)))))
    (testing "repeated singular clauses cannot produce a last-wins fallback"
      (is (nil? (:target repeated-context)))
      (is (= [:target :target]
             (mapv :clause (:target-declarations repeated-context))))
      (is (= [:jvm :native]
             (mapv :value (:target-declarations repeated-context)))))
    (testing "ordinary singular and omitted legacy projections keep their shape"
      (let [singular (reader-namespace/reader-module-context
                      ['(ns legacy.module (:target :jvm))])
            omitted (reader-namespace/reader-module-context ['(ns legacy.module)])]
        (is (= :jvm (:target singular)))
        (is (not (contains? singular :targets)))
        (is (not (contains? singular :target-declarations)))
        (is (= :jvm (:target omitted)))
        (is (not (contains? omitted :targets)))
        (is (not (contains? omitted :target-declarations)))))))

(deftest scalar-select-source-policy-admits-separate-declared-targets
  (let [forms (attach-source-occurrences (scalar-select-forms))
        first-policy (reader-namespace/validate-source-target-request!
                      "selector.uform" forms :js-ts)
        second-policy (reader-namespace/validate-source-target-request!
                       "selector.uform" forms :silicon-i64)]
    (is (= {:module 'convergence.scalar
            :edition :uniform.foundation.0
            :package "convergence"
            :version "0.1.0"
            :phase :run
            :source-path "src/convergence/scalar.uform"
            :profile :core
            :fragment :scalar-select.0
            :declared-targets [:js-ts :silicon-i64]
            :effects #{}
            :capabilities #{}
            :safety :safe}
           first-policy))
    (is (= first-policy second-policy)
        "each request refers to one common normalized source policy")
    (is (nil? (reader-namespace/reject-legacy-target-declarations!
               "legacy.uform"
               ['(ns legacy.module (:profile :hosted) (:target :jvm))])))))

(deftest scalar-select-source-policy-rejects-lossy-or-contradictory-targets
  (let [expect-id (fn [forms target]
                    (let [data (diagnostic-data
                                #(reader-namespace/validate-source-target-request!
                                  "selector.uform"
                                  (attach-source-occurrences forms)
                                  target))]
                      (:id data)))]
    (is (= "U01-TARGET-DUPLICATE-MEMBER"
           (expect-id (scalar-select-forms
                       [:js-ts :js-ts :silicon-i64]) :js-ts)))
    (is (= "U01-TARGET-REQUEST-UNSUPPORTED"
           (expect-id (scalar-select-forms) :jvm)))
    (is (= "U01-TARGET-CONFLICT"
           (expect-id
            [(list 'ns 'convergence.scalar
                   (list :profile :core)
                   (list :target :js-ts)
                   (list :targets #{:js-ts :silicon-i64})
                   (list :effects #{}) (list :capabilities #{})
                   (list :safety :safe) (list :exports '[choose]))
             (second (scalar-select-forms))]
            :js-ts)))
    (is (= "U01-TARGET-LEGACY-PLURAL"
           (let [data (diagnostic-data
                       #(reader-namespace/reject-legacy-target-declarations!
                         "legacy.uform" (scalar-select-forms)))]
             (:id data))))
    (is (= "U01-TARGET-CONFLICT"
           (let [data (diagnostic-data
                       #(reader-namespace/reject-legacy-target-declarations!
                         "legacy.uform"
                         ['(ns legacy.module (:target :jvm)
                           (:targets #{:js-ts :silicon-i64}))]))]
             (:id data))))))

(deftest scalar-select-admits-the-full-s01-finite-expression-fragment
  (let [accepted-bodies
        [["direct-if" '(if flag left right)]
         ["empty-let" '(let [] left)]
         ["sequential-shadowing"
          '(let [left left
                 picked (if flag left right)
                 left picked]
             left)]
         ["nested-if"
          '(if flag (if flag left right) (let [] right))]
         ["boolean-branch-checking-in-unused-binding"
          '(let [ignored (if flag true false)] left)]
         ["minimum-literal" -9223372036854775808N]
         ["maximum-literal" 9223372036854775807N]
         ["boolean-branches" '(let [picked (if flag 1 2)] picked)]]]
    (doseq [[label body] accepted-bodies]
      (let [policy (reader-namespace/source-target-policy
                    "selector.uform"
                    (attach-source-occurrences
                     (scalar-select-body-forms body)))]
        (is (= :scalar-select.0 (:fragment policy)) label)))))

(deftest scalar-select-rejects-malformed-s01-expression-and-bindings
  (let [rejection-id
        (fn [body]
          (let [data (diagnostic-data
                      #(reader-namespace/source-target-policy
                        "selector.uform"
                        (attach-source-occurrences
                         (scalar-select-body-forms body))))]
            (:id data)))]
    (is (= "U01-IF-ARITY" (rejection-id '(if flag left))))
    (is (= "U01-IF-ARITY" (rejection-id '(if flag left right 1))))
    (is (= "U01-BINDING-UNRESOLVED"
           (rejection-id '(if flag left absent))))
    (is (= "U01-IF-TEST-TYPE" (rejection-id '(if left left right))))
    (is (= "U01-IF-BRANCH-TYPE"
           (rejection-id '(if flag true right))))
    (is (= "U01-ENTRY-RESULT-TYPE"
           (rejection-id '(if flag true false))))
    (is (= "U01-BINDING-UNRESOLVED"
           (rejection-id '(let [picked picked] picked))))
    (is (= "U01-I64-RANGE" (rejection-id 9223372036854775808N)))))

(deftest scalar-select-enforces-entry-annotation-and-binding-identity
  (let [parameter-forms
        (fn [parameters body]
          (let [[namespace-form _] (scalar-select-forms)]
            [namespace-form (list 'defn 'choose (vec parameters) body)]))
        id-for
        (fn [forms]
          (some-> (diagnostic-data
                   #(reader-namespace/source-target-policy
                     "selector.uform" (attach-source-occurrences forms)))
                  :id))]
    (is (= "U01-ENTRY-PARAMETERS"
           (id-for (parameter-forms
                    [(with-meta 'flag {:type 'Bool})
                     (with-meta 'left {:type 'I64})
                     (with-meta 'left {:type 'I64})]
                    'left))))
    (is (= "U01-ENTRY-ANNOTATION"
           (id-for (parameter-forms
                    [(with-meta 'flag {:type 'Bool})
                     (with-meta 'left {:type 'Bool})
                     (with-meta 'right {:type 'I64})]
                    'left))))
    (is (= "U01-FRAGMENT-METADATA"
           (id-for (parameter-forms
                    [(with-meta 'flag {:type 'Bool})
                     (with-meta 'left {:type 'I64})
                     (with-meta 'right {:type 'I64})]
                    (list 'let [(with-meta 'picked {:type 'I64}) 'left]
                          'picked)))))))

(deftest scalar-select-rejects-forged-occurrence-identities-and-mixed-targets
  (let [mixed-targets
        (scalar-select-forms [:js-ts "silicon-i64"])
        mixed-data (diagnostic-data
                    #(reader-namespace/source-target-policy
                      "selector.uform"
                      (attach-source-occurrences mixed-targets)))
        forms (attach-source-occurrences (scalar-select-forms))
        definition (second forms)
        definition-edges
        (:uniform.reader/ordered-occurrences (meta definition))
        forged-definition
        (with-meta definition
          (assoc (meta definition)
                 :uniform.reader/ordered-occurrences
                 (assoc definition-edges 1
                        (assoc (definition-edges 1)
                               :child-form-id :forged-name))))
        forged-data (diagnostic-data
                     #(reader-namespace/source-target-policy
                       "selector.uform" [(first forms) forged-definition]))]
    (is (= "U01-TARGET-MEMBER-TYPE" (:id mixed-data)))
    (is (= "U01-FRAGMENT-OCCURRENCES" (:id forged-data)))))

(deftest scalar-select-diagnostics-retain-reader-origin
  (let [forms (attach-source-occurrences
               (scalar-select-body-forms '(if flag left absent)))
        data (diagnostic-data
              #(reader-namespace/source-target-policy
                "selector.uform" forms))]
    (is (= "U01-BINDING-UNRESOLVED" (:id data)))
    (is (= "synthetic.uform" (get-in data [:source-span :source])))
    (is (= :test-source
           (get-in data [:facts :source-origin :kind])))))

(deftest optional-operations-interpose-without-policy-injection
  (let [calls (atom [])
        failure
        (reader-namespace/fail-ns-shape!
         "interposed.uform" :bad "repair"
         {:source-span (fn [path index]
                         (swap! calls conj [:source-span path index])
                         {:custom-span true})
          :fail! (fn [id message data]
                   (swap! calls conj [:fail id])
                   {:id id :message message :data data})})]
    (is (= [[:source-span "interposed.uform" 0] [:fail "L1-NS-SHAPE"]]
           @calls))
    (is (= {:id "L1-NS-SHAPE"
            :message "namespace clause has invalid reader syntax shape"
            :data {:source-span {:custom-span true}
                   :clause :bad
                   :remediation "repair"}}
           failure)))
  (let [calls (atom [])
        marker (ex-info "interposed" {:marker true})]
    (is (= marker
           (try
             (reader-namespace/validate-ns-syntax!
              "interposed.uform" ['(not-ns :invalid-name)]
              {:ns-form? (fn [form]
                           (swap! calls conj [:ns-form? form])
                           true)
               :allowed-ns-clause? (constantly true)
               :fail-ns-shape! (fn [path clause remediation]
                                 (swap! calls conj
                                        [:fail path clause remediation])
                                 (throw marker))})
             (catch clojure.lang.ExceptionInfo ex ex))))
    (is (= :ns-form? (ffirst @calls)))
    (is (= :fail (first (second @calls)))))
  (let [rejection (ex-info "interposed allowed-key rejection" {:marker true})]
    (is (= rejection
           (try
             (reader-namespace/validate-ns-syntax!
              "custom.uform" ['(ns custom.module (:profile :hosted))]
              {:ns-form? reader-namespace/ns-form?
               :allowed-ns-clause? (constantly false)
               :fail-ns-shape! (fn [& _] (throw rejection))})
             (catch clojure.lang.ExceptionInfo ex ex)))
        "the explicit allowed-key operation remains interposable"))
  (let [calls (atom [])
        context
        (reader-namespace/reader-module-context
         ['(anything projected (:custom value))]
         {:ns-form? (fn [form]
                      (swap! calls conj [:ns-form? form])
                      true)
          :form-kind (fn [form]
                       (swap! calls conj [:form-kind form])
                       [:kind form])})]
    (is (= 'projected (:module context)))
    (is (= [{:clause :custom
             :raw-form-kind [:kind '(:custom value)]
             :value-kinds [[:kind 'value]]}]
           (:namespace-clause-syntax context)))
    (is (= 3 (count @calls)))))

(deftest operation-maps-are-exact-and-function-valued
  (doseq [[label invoke expected-keys]
          [[:failure
            #(reader-namespace/fail-ns-shape! "x" :bad "fix" %)
            #{:source-span :fail!}]
           [:validation
            #(reader-namespace/validate-ns-syntax! "x" [] %)
            #{:ns-form? :allowed-ns-clause? :fail-ns-shape!}]
           [:context
            #(reader-namespace/reader-module-context [] %)
            #{:ns-form? :form-kind}]]]
    (doseq [operations [nil
                        {}
                        (assoc (zipmap expected-keys (repeat identity))
                               :extra identity)
                        (assoc (zipmap expected-keys (repeat identity))
                               (first expected-keys) :not-a-function)]]
      (is (thrown? clojure.lang.ExceptionInfo (invoke operations))
          (str label " " (pr-str operations))))))

(deftest reader-namespace-api-dependencies-and-nonclaims-are-explicit
  (is (nil? (find-ns 'uniform.bootstrap))
      "the direct leaf test must not load the bootstrap monolith")
  (let [contract-var
        (get (ns-interns 'uniform.reader-namespace) 'namespace-contract)
        contract (var-get contract-var)]
    (is (true? (:private (meta contract-var))))
    (is (= 'uniform.reader-namespace (:namespace contract)))
    (is (= :stage0-reader-namespace-shape-context-and-source-target-policy
           (:contract-boundary contract)))
    (is (= #{'allowed-ns-clauses 'ns-form? 'fail-ns-shape!
             'validate-ns-syntax! 'reader-module-context
             'source-target-policy 'validate-source-target-request!
             'reject-legacy-target-declarations!}
           (set (keys (:public-api contract)))))
    (is (= #{'allowed-ns-clauses 'ns-form? 'fail-ns-shape!
             'validate-ns-syntax! 'reader-module-context
             'source-target-policy 'validate-source-target-request!
             'reject-legacy-target-declarations!}
           (set (keys (ns-publics 'uniform.reader-namespace)))))
    (is (= #{'str 'diagnostics 'reader-primitives 'source-span}
           (set (keys (ns-aliases 'uniform.reader-namespace)))))
    (is (= ['clojure.string 'uniform.diagnostics 'uniform.reader-primitives
            'uniform.source-span]
           (get-in contract [:dependency-direction :requires])))
    (is (= ['uniform.bootstrap]
           (get-in contract [:dependency-direction :forbids])))
    (doseq [nonclaim [:canonical-c2-reader-authority
                      :l3-namespace-semantic-analysis
                      :general-l3-namespace-policy
                      :bootstrap-orchestration
                      :self-hosted-authority]]
      (is (some #{nonclaim} (get-in contract [:ownership :does-not-own]))))
    (is (true? (:bootstrap-hosted? contract)))
    (is (false? (:canonical-c2-reader? contract)))
    (is (false? (:l3-semantic-analyzer? contract)))
    (is (false? (:self-hosted? contract)))
    (is (= '([form])
           (:arglists (meta #'reader-namespace/ns-form?))))
    (is (= '([source-path clause remediation]
             [source-path clause remediation operations])
           (:arglists (meta #'reader-namespace/fail-ns-shape!))))
    (is (= '([source-path forms] [source-path forms operations])
           (:arglists (meta #'reader-namespace/validate-ns-syntax!))))
    (is (= '([forms] [forms operations])
           (:arglists (meta #'reader-namespace/reader-module-context))))))
