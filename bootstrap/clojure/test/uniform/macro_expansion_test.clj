(ns uniform.macro-expansion-test
  (:require [clojure.test :refer [deftest is testing]]
            [uniform.digest :as digest]
            [uniform.macro-expansion :as macro-expansion]
            [uniform.macro-expansion.artifact :as macro-artifact]
            [uniform.macro-expansion.engine :as engine]
            [uniform.macro-expansion.collection :as collection]
            [uniform.macro-expansion.operations :as operations]))

(defn- syntax
  [syntax-id form index]
  {:syntax-id syntax-id
   :form form
   :span {:source "macro.uform"
          :form-index index
          :start {:line 1 :column 1}
          :end {:line 1 :column 2}}
   :namespace 'example.core
   :origin :source
   :profile :hosted
   :phase :read
   :hygiene []
   :metadata {}
   :generated-origin []})

(defn- fail-data
  [operation]
  (try
    (operation)
    nil
    (catch clojure.lang.ExceptionInfo exception
      (ex-data exception))))

(deftest macro-expansion-contract-is-narrow-and-acyclic
  (let [contract-var (get (ns-interns 'uniform.macro-expansion)
                          'namespace-contract)
        contract (var-get contract-var)]
    (is (true? (:private (meta contract-var))))
    (is (= 'uniform.macro-expansion (:namespace contract)))
    (is (= :hosted-stage0-macro-expansion-engine
           (:contract-boundary contract)))
    (is (= (set (keys (:public-api contract)))
           (set (keys (ns-publics 'uniform.macro-expansion)))))
    (doseq [[symbol {:keys [arglists]}] (:public-api contract)
            :when arglists]
      (is (every? (set (:arglists (meta (get (ns-publics 'uniform.macro-expansion)
                                              symbol))))
                  arglists)
          symbol))
    (is (true? (get-in contract [:operation-interposition
                                 :partial-overrides?])))
    (is (true? (get-in contract [:operation-interposition
                                 :leaf-functions-add-final-operations-argument?])))
    (is (= ['clojure.core 'clojure.set 'uniform.digest 'uniform.reader]
           (get-in contract [:dependency-direction :requires])))
    (is (= ['uniform.bootstrap 'uniform.diagnostics]
           (get-in contract [:dependency-direction :forbids])))
    (doseq [nonclaim [:canonical-c4-authority
                      :uniform-sh05-macro-authority
                      :source-authentication
                      :macro-proof-authority
                      :self-hosting
                      :equivalence
                      :release
                      :seed-retirement
                      :downstream-profile-type-effect-or-safety-checks]]
      (is (some #{nonclaim}
                (get-in contract [:ownership :does-not-own]))
          nonclaim))
    (is (not-any? #(#{'uniform.bootstrap 'uniform.diagnostics}
                    (ns-name (val %)))
                  (ns-aliases 'uniform.macro-expansion)))
    (is (nil? (find-ns 'uniform.bootstrap)))
    (is (true? (:bootstrap-hosted? contract)))
    (is (true? (:clojure-seed-boundary? contract)))
    (is (false? (:canonical-c4-authority? contract)))
    (is (false? (:self-hosted? contract)))
    (is (false? (:proof-authority? contract)))))

(deftest template-expansion-preserves-stage0-shapes
  (let [expanded
        (macro-expansion/expand-template
         {'value 7
          'body ['a 'b]}
         '(do (unquote value) (splice-unquote body)))]
    (is (= '(do 7 a b) expanded))
    (is (= {:fixed ['x]
            :rest 'body}
           (macro-expansion/parse-param-list '[x & body])))
    (is (= {:fixed ['x 'y]
            :rest nil}
           (macro-expansion/parse-param-list '[x y])))
    (is (= {'x 1 'body [2 3]}
           (macro-expansion/bind-macro-arguments
            {:params {:fixed ['x] :rest 'body}}
            [1 2 3]
            {:form-index 0})))
    (is (= '(def add (fn [x] (+ x 1)))
           (macro-expansion/builtin-defn-output
            ['add '[x] '(+ x 1)]
            {:form-index 1})))
    (is (= '(if true (do :ok) nil)
           (macro-expansion/builtin-when-output
            [true :ok]
            {:form-index 2})))
    (is (= '(inc value)
           (macro-expansion/builtin-thread-first-output
            ['value '(inc)]
            {:form-index 3})))))

(deftest registry-and-expansion-preserve-trace-and-origin
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        trace (atom [])
        result (macro-expansion/expand-syntax-object
                registry module call trace 0)]
    (is (= 'example.core/twice
           (:identity (get registry 'twice))))
    (is (= '(+ 4 4) (:form result)))
    (is (= :generated (:origin result)))
    (is (= :macro-expanded (:phase result)))
    (is (= 1 (count @trace)))
    (is (= 'example.core/twice (:macro (first @trace))))
    (is (= "s-call" (:input-syntax-id (first @trace))))
    (is (seq (:generated-origin (first @trace))))
    (is (re-find #"^sha256:" (:input-hash (first @trace))))
    (is (re-find #"^sha256:" (:output-hash (first @trace))))
    (is (= :macro-definition
           (:phase (macro-expansion/expand-syntax-object
                    registry module definition (atom []) 0))))))

(deftest expansion-digests-are-shared-between-origin-and-trace
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        hash-inputs (atom [])
        ops {:sha256-hex (fn [value]
                           (swap! hash-inputs conj value)
                           (digest/sha256-hex value))}
        trace (atom [])
        result (macro-expansion/expand-syntax-object
                registry module call trace 0 ops)
        origin (first (:generated-origin result))
        record (first @trace)
        expected-input-hash
        (str "sha256:" (digest/sha256-hex (pr-str '(twice 4))))
        expected-output-hash
        (str "sha256:" (digest/sha256-hex (pr-str '(+ 4 4))))]
    (is (= [(pr-str '(twice 4)) (pr-str '(+ 4 4))]
           @hash-inputs))
    (is (= expected-input-hash (:input-hash origin) (:input-hash record)))
    (is (= expected-output-hash (:output-hash origin) (:output-hash record)))
    (is (= origin (first (:generated-origin record))))))

(deftest custom-origin-digests-do-not-supply-trace-digests
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        hash-inputs (atom [])
        origin-calls (atom [])
        injected-origin [{:from :injected
                          :input-hash "sha256:forged-input"
                          :output-hash "sha256:forged-output"}]
        ops {:sha256-hex (fn [value]
                           (swap! hash-inputs conj value)
                           (digest/sha256-hex value))
             :expansion-generated-origin
             (fn [macro syntax input output]
               (swap! origin-calls conj [macro syntax input output])
               injected-origin)}
        trace (atom [])
        result (macro-expansion/expand-syntax-object
                registry module call trace 0 ops)
        record (first @trace)
        expected-input-hash
        (str "sha256:" (digest/sha256-hex (pr-str (nth (first @origin-calls) 2))))
        expected-output-hash
        (str "sha256:" (digest/sha256-hex (pr-str (nth (first @origin-calls) 3))))]
    (is (= 1 (count @origin-calls)))
    (is (= 2 (count @hash-inputs)))
    (is (= injected-origin (:generated-origin result)))
    (is (= injected-origin (:generated-origin record)))
    (is (= expected-input-hash (:input-hash record)))
    (is (= expected-output-hash (:output-hash record)))
    (is (not= "sha256:forged-input" (:input-hash record)))
    (is (not= "sha256:forged-output" (:output-hash record)))
    (is (= "s-call" (get-in (first @origin-calls) [1 :syntax-id])))))

(deftest var-backed-hash-interposition-does-not-poison-default-trace
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        real-sha256 digest/sha256-hex
        hash-var #'digest/sha256-hex
        actual-inputs (atom [])
        ops (assoc (operations/default-ops)
                   :sha256-hex hash-var
                   :expansion-generated-origin
                   (fn [macro syntax input output]
                     (with-redefs [digest/sha256-hex (constantly "forged")]
                       (engine/generated-origin
                        macro syntax input output {:sha256-hex hash-var}))))
        trace (atom [])
        result
        (with-redefs [digest/sha256-hex
                      (fn [value]
                        (swap! actual-inputs conj value)
                        (real-sha256 value))]
          (engine/expand-syntax-object registry module call trace 0 ops))
        record (first @trace)]
    (is (= "sha256:forged"
           (get-in result [:generated-origin 0 :input-hash])))
    (is (= "sha256:forged"
           (get-in result [:generated-origin 0 :output-hash])))
    (is (= [(pr-str '(twice 4)) (pr-str '(+ 4 4))]
           @actual-inputs))
    (is (= (str "sha256:" (real-sha256 (pr-str '(twice 4))))
           (:input-hash record)))
    (is (= (str "sha256:" (real-sha256 (pr-str '(+ 4 4))))
           (:output-hash record)))
    (is (not= "sha256:forged" (:input-hash record)))
    (is (not= "sha256:forged" (:output-hash record)))))

(deftest custom-trace-hook-retains-injected-record-and-default-origin
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        hash-inputs (atom [])
        trace-calls (atom [])
        injected-trace {:kind :injected-trace}
        ops {:sha256-hex (fn [value]
                           (swap! hash-inputs conj value)
                           (digest/sha256-hex value))
             :expansion-trace-record
             (fn [module macro syntax input output origin depth]
               (swap! trace-calls conj
                      [module macro syntax input output origin depth])
               injected-trace)}
        trace (atom [])
        result (macro-expansion/expand-syntax-object
                registry module call trace 0 ops)
        origin (first (:generated-origin result))]
    (is (= 2 (count @hash-inputs)))
    (is (= [injected-trace] @trace))
    (is (= 1 (count @trace-calls)))
    (is (= origin (get-in (first @trace-calls) [5 0])))
    (is (re-find #"^sha256:" (:input-hash origin)))
    (is (re-find #"^sha256:" (:output-hash origin)))))

(deftest diagnostic-trace-override-cannot-redirect-ordered-expansions
  (let [module {:module 'example.core :profile :hosted :target :jvm
                :effects #{} :capabilities #{} :safety :safe :metadata {}}
        records [(syntax "ns" '(ns example.core) 0)
                 (syntax "macro" '(defmacro twice [x]
                                    (syntax-quote (+ (unquote x) (unquote x)))) 1)
                 (syntax "call" '(twice 4) 2)]
        artifact #(macro-artifact/from-records "macro.uform" "" records module records {} %)
        baseline (artifact {})
        expected (:ordered-occurrence-stream baseline)
        forged {:expansion-id :wrong :output-node-ids [:wrong]
                :input-syntax-id "ns" :macro 'wrong :hygiene-policy :wrong
                :generated-origin [{:kind :forged}]}
        changed (artifact {:expansion-trace-record (constantly forged)})]
    (is (= [forged] (:macro-expansion-trace changed)))
    (is (seq (get-in expected [:expansions 0 :output-node-ids])))
    (is (= (:generated-origin-source-map baseline) (:generated-origin-source-map changed)))
    (is (= (:hygiene-marks baseline) (:hygiene-marks changed)))
    (is (= expected (:ordered-occurrence-stream changed)))))

(deftest empty-custom-origin-hook-still-rejects-provenance
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        failure (fail-data
                 #(macro-expansion/expand-syntax-object
                   registry module call (atom []) 0
                   {:expansion-generated-origin (fn [& _] [])}))]
    (is (= "L4-PROVENANCE-MISSING" (:id failure)))))

(deftest cycle-detection-allows-siblings-and-rejects-mutual-recursion
  (let [module {:module 'example.core
                :profile :hosted
                :target :jvm
                :metadata {}}
        definition (syntax "s-defmacro"
                           '(defmacro twice [x]
                              (syntax-quote (+ (unquote x) (unquote x))))
                           1)
        call (syntax "s-call" '(twice 4) 2)
        registry (macro-expansion/macro-registry module [definition call])
        sibling-trace (atom [])
        sibling (macro-expansion/expand-syntax-object
                 registry module
                 (syntax "siblings" '(do (twice 4) (twice 5)) 3)
                 sibling-trace
                 0)
        macro-record
        (fn [identity output]
          {:identity identity
           :version "1"
           :macro-namespace 'example
           :kind :built-in
           :build-effects #{}
           :required-build-capabilities #{}
           :hygiene-policy :hygienic
           :expander (fn [_ _] output)})
        mutual-registry
        {'a (macro-record 'example/a '(b))
         'b (macro-record 'example/b '(a))}
        mutual-failure (fail-data
                        #(macro-expansion/expand-syntax-object
                          mutual-registry
                          module
                          (syntax "mutual" '(a) 4)
                          (atom [])
                          0))]
    (is (= '(do (+ 4 4) (+ 5 5)) (:form sibling)))
    (is (= 2 (count @sibling-trace)))
    (is (= "L4-EXPANSION-DEPTH" (:id mutual-failure)))
    (is (= :recursive-expansion-cycle (:reason mutual-failure)))))

(deftest guards-use-injected-bootstrap-operations
  (let [failures (atom [])
        ops {:fail! (fn [id message data]
                      (swap! failures conj [id message data])
                      (throw (ex-info message (assoc data :id id))))}
        invalid-params (fail-data
                        #(macro-expansion/parse-param-list
                          '[x 1]
                          ops))
        invalid-template (fail-data
                          #(macro-expansion/expand-template
                            {}
                            '(unquote missing)
                            ops))
        invalid-profile (fail-data
                         #(macro-expansion/assert-generated-profile!
                           {:profile :core}
                           {:identity 'example/m}
                           '(host-reflect secret)
                           {:form-index 4}
                           ops))]
    (is (= "L4-MACRO-NOT-SYNTAX" (:id invalid-params)))
    (is (= "L4-MACRO-NOT-SYNTAX" (:id invalid-template)))
    (is (= "L4-GENERATED-PROFILE" (:id invalid-profile)))
    (is (= ["L4-MACRO-NOT-SYNTAX"
            "L4-MACRO-NOT-SYNTAX"
            "L4-GENERATED-PROFILE"]
           (mapv first @failures)))))

(deftest finite-metadata-progress-is-not-a-recursive-cycle
  (let [call (fn [remaining]
               (list 'countdown (with-meta 'value {:remaining remaining})))
        macro {:identity 'example/countdown
               :version "1"
               :macro-namespace 'example
               :kind :built-in
               :build-effects #{}
               :required-build-capabilities #{}
               :hygiene-policy :hygienic
               :expander (fn [[argument] _]
                           (let [remaining (:remaining (meta argument))]
                             (if (pos? remaining)
                               (call (dec remaining))
                               :finished)))}
        trace (atom [])
        result (binding [*print-length* 1 *print-level* 1]
                 (macro-expansion/expand-syntax-object
                  {'countdown macro}
                  {:profile :hosted :metadata {}}
                  (syntax "metadata-progress" (call 3) 7)
                  trace 0))]
    (is (= :finished (:form result)))
    (is (= 4 (count @trace)))))

(deftest safety-cycle-and-provenance-rejections-remain-exact
  (let [span {:source "macro.uform" :form-index 4}
        effect :build/env
        undeclared (fail-data
                    #(macro-expansion/assert-build-effects!
                      {:metadata {:build-grants #{effect}}}
                      {:identity 'example/effect
                       :build-effects #{}
                       :uses-build-effects #{effect}}
                      span))
        ungranted (fail-data
                   #(macro-expansion/assert-build-effects!
                     {:metadata {:build-grants #{}}}
                     {:identity 'example/effect
                      :build-effects #{effect}
                      :uses-build-effects #{effect}}
                     span))
        capture (fail-data
                 #(macro-expansion/assert-hygiene!
                   {:identity 'example/capture
                    :hygiene-policy :hygienic}
                   ['captured]
                   '(let [captured 1] captured)
                   span))
        generated-unsafe (fail-data
                          #(macro-expansion/assert-generated-unsafe!
                            {:safety :safe}
                            {:identity 'example/unsafe
                             :allow-unsafe? false}
                            '(unsafe operation)
                            span))
        recursive-macro {:identity 'example/again
                         :version "1"
                         :macro-namespace 'example
                         :kind :built-in
                         :build-effects #{}
                         :required-build-capabilities #{}
                         :hygiene-policy :hygienic
                         :expander (fn [_ _] '(again))}
        cycle (fail-data
               #(macro-expansion/expand-syntax-object
                 {'again recursive-macro}
                 {:profile :hosted :metadata {}}
                 (syntax "recursive" '(again) 5)
                 (atom [])
                 0))
        mutual-cycle (fail-data
                      #(macro-expansion/expand-syntax-object
                        {'left (assoc recursive-macro
                                      :expander (fn [_ _] '(right)))
                         'right (assoc recursive-macro
                                       :expander (fn [_ _] '(left)))}
                        {:profile :hosted :metadata {}}
                        (syntax "mutual-recursive" '(left) 5)
                        (atom []) 0))
        finite-length 40
        finite-registry
        (into {}
              (map (fn [index]
                     (let [name (symbol (str "m" index))
                           output (if (= index (dec finite-length))
                                    :finished
                                    (list (symbol (str "m" (inc index)))))]
                       [name {:identity (symbol "example" (str "m" index))
                              :version "1"
                              :macro-namespace 'example
                              :kind :built-in
                              :build-effects #{}
                              :required-build-capabilities #{}
                              :hygiene-policy :hygienic
                              :expander (fn [_ _] output)}]))
                   (range finite-length)))
        finite-trace (atom [])
        finite (macro-expansion/expand-syntax-object
                finite-registry
                {:profile :hosted :metadata {}}
                (syntax "finite" '(m0) 6)
                finite-trace
                0)
        missing-origin (fail-data
                        #(macro-expansion/expand-syntax-object
                          {'missing {:identity 'example/missing
                                     :version "1"
                                     :macro-namespace 'example
                                     :kind :built-in
                                     :build-effects #{}
                                     :required-build-capabilities #{}
                                     :hygiene-policy :hygienic
                                     :omit-generated-origin? true
                                     :expander (fn [_ _] :done)}}
                          {:profile :hosted :metadata {}}
                          (syntax "missing-origin" '(missing) 6)
                          (atom [])
                          0))
        malformed-return (fail-data
                          #(macro-expansion/parse-syntax-template
                            {:identity 'example/not-syntax
                             :body ['(+ 1 2)]}
                            span))]
    (is (= "L4-BUILD-EFFECT" (:id undeclared)))
    (is (= effect (:effect undeclared)))
    (is (= "L4-BUILD-EFFECT" (:id ungranted)))
    (is (= effect (:effect ungranted)))
    (is (= "L4-HYGIENE-CAPTURE" (:id capture)))
    (is (= 'captured (:symbol capture)))
    (is (= "L4-GENERATED-UNSAFE" (:id generated-unsafe)))
    (is (= "L4-EXPANSION-DEPTH" (:id cycle)))
    (is (= :recursive-expansion-cycle (:reason cycle)))
    (is (= "L4-EXPANSION-DEPTH" (:id mutual-cycle)))
    (is (= :recursive-expansion-cycle (:reason mutual-cycle)))
    (is (= :finished (:form finite)))
    (is (= finite-length (count @finite-trace)))
    (is (= (dec finite-length) (:depth (last @finite-trace))))
    (is (= "L4-PROVENANCE-MISSING" (:id missing-origin)))
    (is (= "L4-MACRO-NOT-SYNTAX" (:id malformed-return)))))

(deftest helper-interposition-and-operation-validation-are-explicit
  (let [calls (atom [])
        template (macro-expansion/expand-template
                  {}
                  '(unquote ignored)
                  {:macro-env-value (fn [env symbol]
                                      (swap! calls conj [:env env symbol])
                                      :interposed)})
        threaded (macro-expansion/builtin-thread-first-output
                  [:start :a :b]
                  {:form-index 0}
                  {:thread-first-step (fn [value step]
                                        (swap! calls conj [:thread value step])
                                        [value step])})
        invalid (fail-data
                 #(macro-expansion/parse-param-list
                   '[x]
                   {:unexpected identity}))]
    (is (= :interposed template))
    (is (= [[:start :a] :b] threaded))
    (is (= [[:env {} 'ignored]
            [:thread :start :a]
            [:thread [:start :a] :b]]
           @calls))
    (is (= "STAGE0-MACRO-EXPANSION-OPERATIONS" (:id invalid)))
    (is (= #{:unexpected} (:unexpected-operation-keys invalid)))))

(deftest artifact-projection-is-ordered-and-nonauthoritative
  (let [module {:module 'example.core
                :source-path "macro.uform"
                :profile :hosted
                :target :jvm
                :effects #{}
                :capabilities #{}
                :safety :safe
                :metadata {}}
        records [(syntax "s-ns" '(ns example.core) 0)
                 (syntax "s-defmacro"
                         '(defmacro twice [x]
                            (syntax-quote (+ (unquote x) (unquote x))))
                         1)
                 (syntax "s-call" '(twice 4) 2)]
        artifact (macro-expansion/macro-source-artifact-from-records
                  "macro.uform" "" records module records)]
    (is (= :uniform/stage0-macro-artifact (:kind artifact)))
    (is (= :macro-expansion (get-in artifact [:pass :name])))
    (is (= [(list '+ 4 4)]
           (:expanded-forms artifact)))
    (is (= '(+ 4 4) (first (:expanded-forms artifact))))
    (is (= 1 (count (:macro-expansion-trace artifact))))
    (is (= [collection/collection-duplicate-diagnostic-extension]
           (:diagnostic-extensions artifact)))
    (is (= [:source :generated]
           (mapv :origin (:expanded-syntax-object-stream artifact))))
    (is (seq (:generated-origin-source-map artifact)))
    (is (= :hosted (get-in artifact [:module :profile])))
    (is (not (contains? artifact :canonical-c4-authority?)))
    (is (not (contains? artifact :self-hosted?)))))


(defn- ordered-test-collection [kind values]
  (let [parent :test-parent
        edges (mapv (fn [ordinal value]
                      {:occurrence-id [parent ordinal] :ordinal ordinal
                       :form-id (keyword (str "test-form-" ordinal))
                       :child-form-id (keyword (str "test-form-" ordinal))
                       :role (case kind
                               :map (if (even? ordinal) :map-key :map-value)
                               :set :set-item :vector :vector-item :operand)
                       :value value
                       :span {:source "test.uform" :start ordinal :end (inc ordinal)}
                       :token-id [:test-token ordinal]
                       :raw (pr-str value)
                       :origin {:kind :source :ordinal ordinal}})
                    (range) values)]
    (collection/materialize kind edges)))

(defn- source-macro [name params body]
  {:identity (symbol "example" (str name)) :name name :version "test-v1"
   :macro-namespace 'example.core :kind :source :params {:fixed (vec params) :rest nil}
   :source-span {:source "macro-def.uform" :form-index 0}
   :body [body] :build-effects #{} :uses-build-effects #{}
   :required-build-capabilities #{} :hygiene-policy :hygienic
   :output-contract :uniform-syntax})

(defn- expand-source-macro [name params body args]
  (let [form (ordered-test-collection :list (into [name] args))
        macro (source-macro name params body)
        trace (atom [])
        expanded (macro-expansion/expand-syntax-object
                  {name macro} {:module 'example.core :profile :hosted :safety :safe}
                  (assoc (syntax :macro-call form 3) :form form) trace 0)]
    [expanded trace macro]))

(deftest static-duplicates-are-found-across-dynamic-occurrences
  (let [map-form (ordered-test-collection :map [:x 1 '(dynamic-key) '(tick :middle) :x 2])
        set-form (ordered-test-collection :set [:x '(tick :middle) :x])
        dynamic-form (ordered-test-collection :set ['(same) '(same)])
        legacy-failures
        (mapv (fn [values]
                (fail-data #(collection/check-static-duplicates!
                             [(ordered-test-collection :set values)]
                             operations/fail-default!)))
              [[true true] ["same" "same"] [:qualified/x :qualified/x]])
        map-failure (fail-data #(collection/check-static-duplicates!
                                 [map-form] operations/fail-default!))
        set-failure (fail-data #(collection/check-static-duplicates!
                                 [set-form] operations/fail-default!))]
    (is (= "C4-COLLECTION-DUPLICATE" (:id map-failure)))
    (is (= :S00-static-literal (:rule map-failure)))
    (is (= [0] (:first-path map-failure)))
    (is (= [4] (:repeated-path map-failure)))
    (is (= :test-form-0 (:first-form-id map-failure)))
    (is (= :test-form-4 (:repeated-form-id map-failure)))
    (is (= [:test-token 4] (:token-id map-failure)))
    (is (= ":x" (:raw map-failure)))
    (is (= "C4-COLLECTION-DUPLICATE" (:id set-failure)))
    (is (= :S00-static-literal (:rule set-failure)))
    (is (= [0] (:first-path set-failure)))
    (is (= [2] (:repeated-path set-failure)))
    (is (= :test-form-0 (:first-form-id set-failure)))
    (is (= :test-form-2 (:repeated-form-id set-failure)))
    (is (every? #(= "C2-SET" (:id %)) legacy-failures))
    (is (every? #(= :legacy-hosted-static (:rule %)) legacy-failures))
    (is (every? #(contains? % :facts) legacy-failures))
    (is (every? #(and (:token-id %) (:raw %)) legacy-failures))
    (is (= [dynamic-form]
           (collection/check-static-duplicates! [dynamic-form]
                                                operations/fail-default!)))))

(deftest restricted-ordered-collection-macro-constructors
  (let [argument-map (ordered-test-collection :map
                                              [:z '(println "z") :a '(println "a")])
        [identity-map _ _] (expand-source-macro 'identity-map ['m] 'm [argument-map])
        map-args ['(println "z") '(println "a")]
        make-map-template (ordered-test-collection :map [:z 'z :a 'a])
        [make-map _ _] (expand-source-macro 'make-map ['z 'a]
                                            make-map-template map-args)
        reverse-template (ordered-test-collection :map [:a 'a :z 'z])
        [reverse-map _ _] (expand-source-macro 'reverse-map ['z 'a]
                                               reverse-template map-args)
        set-template (ordered-test-collection :set ['z 'a])
        [make-set _ _] (expand-source-macro 'make-set ['z 'a]
                                            set-template map-args)
        numeric-duplicate-template (ordered-test-collection :map [:x 1 :x 2])
        [numeric-duplicate _ _] (expand-source-macro 'numeric-duplicate []
                                                      numeric-duplicate-template [])
        duplicate-template (ordered-test-collection :map [:x 'x :x 'x])
        [duplicate-map _ _] (expand-source-macro 'duplicate-map ['x]
                                                 duplicate-template [1])
        duplicate-input-set (ordered-test-collection :set [:x :x])
        [pass-set _ _] (expand-source-macro 'pass ['x] 'x [duplicate-input-set])
        set-input (ordered-test-collection :set [:z :a])
        [identity-set _ _] (expand-source-macro 'identity-set ['s] 's [set-input])
        [identity-symbol _ _] (expand-source-macro 'identity ['x] 'x ['flag])
        scalar-error (fail-data #(expand-source-macro 'scalar [] 42 []))
        free-variable-error
        (fail-data #(expand-source-macro 'free-map []
                                         (ordered-test-collection :map [:x 'unbound]) []))
        untracked-map-error
        (fail-data #(expand-source-macro 'untracked-map ['x] (hash-map :x 'x) [1]))
        untracked-set-error
        (fail-data #(expand-source-macro 'untracked-set [] #{:x} []))
        duplicate-error (fail-data #(collection/check-static-duplicates!
                                     [(:form duplicate-map)] operations/fail-default!))
        numeric-duplicate-error
        (fail-data #(collection/check-static-duplicates!
                     [(:form numeric-duplicate)] operations/fail-default!))
        pass-error (fail-data #(collection/check-static-duplicates!
                                [(:form pass-set)] operations/fail-default!))
        identity-edges (collection/ordered-occurrences (:form identity-map))
        make-map-edges (collection/ordered-occurrences (:form make-map))
        reverse-edges (collection/ordered-occurrences (:form reverse-map))
        set-edges (collection/ordered-occurrences (:form make-set))
        identity-set-edges (collection/ordered-occurrences (:form identity-set))]
    (is (= [:z :a] (mapv :value (take-nth 2 identity-edges))))
    (is (= map-args (mapv :value (take-nth 2 (rest identity-edges)))))
    (is (= [:z :a] (mapv :value (take-nth 2 make-map-edges))))
    (is (= map-args (mapv :value (take-nth 2 (rest make-map-edges)))))
    (is (= [:a :z] (mapv :value (take-nth 2 reverse-edges))))
    (is (= (reverse map-args)
           (mapv :value (take-nth 2 (rest reverse-edges)))))
    (is (= map-args (mapv :value set-edges)))
    (is (= [:z :a] (mapv :value identity-set-edges)))
    (is (= 'flag (:form identity-symbol)))
    (is (some? (:syntax-id identity-symbol)))
    (is (not (contains? (or (meta (:form identity-symbol)) {})
                        collection/node-id-key)))
    (is (= [:x 1 :x 1] (mapv :value (collection/ordered-occurrences
                                      (:form duplicate-map)))))
    (is (= [:x 1 :x 2] (mapv :value (collection/ordered-occurrences
                                      (:form numeric-duplicate)))))
    (is (= 2 (count (collection/ordered-occurrences (:form pass-set)))))
    (is (= "C4-COLLECTION-DUPLICATE" (:id duplicate-error)))
    (is (= "C4-COLLECTION-DUPLICATE" (:id pass-error)))
    (is (= "C4-COLLECTION-DUPLICATE" (:id numeric-duplicate-error)))
    (is (= :S00-static-literal (:rule duplicate-error)))
    (is (= :S00-static-literal (:rule pass-error)))
    (is (= [0] (:first-path duplicate-error)))
    (is (= [2] (:repeated-path duplicate-error)))
    (is (= [2] (:repeated-path numeric-duplicate-error)))
    (is (= "L4-MACRO-NOT-SYNTAX" (:id scalar-error)))
    (is (= "L4-MACRO-NOT-SYNTAX" (:id free-variable-error)))
    (is (= "C4-TRACE" (:id untracked-map-error)))
    (is (= "C4-TRACE" (:id untracked-set-error)))
    (is (= :test-form-1 (:source-form-id (second make-map-edges))))
    (is (= :test-form-1 (get-in (second make-map-edges) [:substitution-origin :form-id])))))

(deftest quoted-data-is-inert-and-reports-parent-duplicate-before-value
  (let [nested-duplicate (ordered-test-collection :set [:z :z])
        quoted-map (ordered-test-collection :map [:x nil :x nested-duplicate])
        quote-form (ordered-test-collection :list ['quote quoted-map])
        failure (fail-data #(collection/check-static-duplicates!
                             [quote-form] operations/fail-default!))
        repeated-vector (ordered-test-collection :vector [:x :x])
        allowed-quote (ordered-test-collection :list ['quote repeated-vector])]
    (is (= "C4-COLLECTION-DUPLICATE" (:id failure)))
    (is (= :D16-quoted-datum (:rule failure)))
    (is (= [0] (:first-path failure)))
    (is (= [2] (:repeated-path failure)))
    (is (= :test-form-0 (:first-form-id failure)))
    (is (= :test-form-2 (:repeated-form-id failure)))
    (is (= [allowed-quote]
           (collection/check-static-duplicates! [allowed-quote]
                                                operations/fail-default!)))))

(deftest quoted-datum-key-preserves-structural-and-numeric-equality
  (let [map-ab (ordered-test-collection :map [:a 1 :b 2])
        map-ba (ordered-test-collection :map [:b 2 :a 1])
        set-ab (ordered-test-collection :set [:a :b])
        set-ba (ordered-test-collection :set [:b :a])
        list-vector-set (ordered-test-collection :set [(list :x) [:x]])
        nested-duplicate (ordered-test-collection :set [:same :same])
        nested-quote (ordered-test-collection :list ['quote [:outer nested-duplicate]])
        nested-failure (fail-data #(collection/check-static-duplicates!
                                    [nested-quote] operations/fail-default!))
        huge-scale (java.math.BigDecimal.
                    java.math.BigInteger/ONE Integer/MAX_VALUE)]
    (is (= (collection/quoted-datum-key map-ab)
           (collection/quoted-datum-key map-ba)))
    (is (= (collection/quoted-datum-key set-ab)
           (collection/quoted-datum-key set-ba)))
    (is (= :set (first (collection/quoted-datum-key list-vector-set))))
    (is (= (collection/quoted-datum-key 1N)
           (collection/quoted-datum-key (java.math.BigDecimal. "1.000"))))
    (is (= (collection/quoted-datum-key map-ab)
           (collection/quoted-key map-ab)))
    (is (= (collection/quoted-datum-key 1/2)
           (collection/quoted-datum-key (java.math.BigDecimal. "0.50"))))
    (is (not= (collection/quoted-datum-key 1/3)
              (collection/quoted-datum-key (java.math.BigDecimal. "0.333333"))))
    (is (not= (collection/quoted-datum-key 1N)
              (collection/quoted-datum-key 1.0)))
    (is (= (collection/quoted-datum-key 0.0)
           (collection/quoted-datum-key -0.0)))
    (is (not= (collection/quoted-datum-key (float 0.0))
              (collection/quoted-datum-key 0.0)))
    (is (= (collection/quoted-datum-key (Float/intBitsToFloat 2143289345))
           (collection/quoted-datum-key (Float/intBitsToFloat 2143289346))))
    (is (vector? (collection/quoted-datum-key huge-scale)))
    (is (= [1 0] (:first-path nested-failure)))
    (is (= [1 1] (:repeated-path nested-failure)))
    (is (= :D16-quoted-datum (:rule nested-failure)))))

(deftest artifact-checks-expanded-duplicates-in-unselected-cascade-branches
  (let [duplicate-set (ordered-test-collection :set [:x '(dynamic-member) :x])
        registry {'outer {:identity 'example/outer :version "1" :macro-namespace 'example
                          :kind :built-in :build-effects #{}
                          :required-build-capabilities #{} :hygiene-policy :hygienic
                          :expander (fn [_ _] '(inner))}
                  'inner {:identity 'example/inner :version "1" :macro-namespace 'example
                          :kind :built-in :build-effects #{}
                          :required-build-capabilities #{} :hygiene-policy :hygienic
                          :expander (fn [_ _] duplicate-set)}}
        module {:module 'example.core :profile :hosted :target :jvm
                :effects #{} :capabilities #{} :safety :safe :metadata {}}
        records [(syntax "s-ns" '(ns example.core) 0)
                 (syntax "s-if" '(if true 1 (outer)) 1)]
        failure (fail-data
                 #(macro-artifact/from-records
                   "macro.uform" "(ns example.core) (if true 1 (outer))"
                   records module records {} {:macro-registry (fn [_ _] registry)}))]
    (is (= "C4-COLLECTION-DUPLICATE" (:id failure)))
    (is (= :S00-static-literal (:rule failure)))
    (is (= (last (:callsite-spans failure)) (:callsite-span failure)))
    (is (seq (:callsite-spans failure)))
    (is (= :test-form-0 (:first-form-id failure)))
    (is (= :test-form-2 (:repeated-form-id failure)))
    (is (= ["example/outer" "example/inner"]
           (mapv (comp str :macro)
                 (filter :macro (:repeated-origin-chain failure)))))))

(deftest quote-suppresses-macro-expansion-and-preserves-cascade-ancestry
  (let [registry {'twice {:identity 'example/twice :version "1" :macro-namespace 'example
                          :kind :built-in :build-effects #{}
                          :required-build-capabilities #{} :hygiene-policy :hygienic
                          :expander (fn [_ _] :expanded)}}
        quote-trace (atom [])
        quote-result (macro-expansion/expand-syntax-object
                      registry {:profile :hosted} (syntax "quoted" '(quote (twice x)) 0)
                      quote-trace 0)
        cascade-registry
        {'outer {:identity 'example/outer :version "1" :macro-namespace 'example
                 :kind :built-in :build-effects #{} :required-build-capabilities #{}
                 :hygiene-policy :hygienic :expander (fn [_ _] '(inner))}
         'inner {:identity 'example/inner :version "1" :macro-namespace 'example
                 :kind :built-in :build-effects #{} :required-build-capabilities #{}
                 :hygiene-policy :hygienic :expander (fn [_ _] :leaf)}}
        trace (atom [])
        result (macro-expansion/expand-syntax-object cascade-registry {:profile :hosted}
                                                     (syntax "cascade" '(outer) 1) trace 0)
        stream (collection/occurrence-stream [result]
                                             (get (meta trace) collection/expansion-records-key)
                                             {:module 'example.core} "(outer)" cascade-registry)
        unused-registry (assoc cascade-registry 'unused
                               {:identity 'example/unused :version "1" :macro-namespace 'example
                                :kind :built-in :build-effects #{}
                                :required-build-capabilities #{} :hygiene-policy :hygienic
                                :params {:fixed []} :body '(literal-body)
                                :expander (fn [_ _] :unused)})
        relocated-registry (update cascade-registry 'outer
                                   assoc :source-span {:source "/different/checkout/macro.uform"
                                                       :start 200})
        expansions (:expansions stream)]
    (is (= '(quote (twice x)) (:form quote-result)))
    (is (empty? @quote-trace))
    (is (= :leaf (:form result)))
    (is (= 2 (count expansions)))
    (is (empty? (:output-node-ids (first expansions))))
    (is (= 1 (count (:output-node-ids (second expansions)))))
    (is (= (:expansion-id (first expansions)) (:parent-expansion-id (second expansions))))
    (is (= (collection/macro-environment-sha256 cascade-registry)
           (:macro-environment-sha256 stream)))
    (is (= (:macro-environment-sha256 stream)
           (collection/macro-environment-sha256 relocated-registry)))
    (is (not= (:macro-environment-sha256 stream)
              (collection/macro-environment-sha256 unused-registry)))))

(deftest expansion-outputs-retain-trace-order-and-direct-node-order
  ;; Direct ownership can return to the enclosing macro after an inner
  ;; expansion. Equal literals are separate nodes and unowned nodes stay out.
  (let [owners [:outer :inner nil :outer :inner :outer]
        forms (mapv (fn [i owner]
                      (assoc (syntax (str "node-" i) :same i) :direct-expansion-id owner))
                    (range) owners)
        records (mapv #(hash-map :expansion-id %) [:inner :empty :outer])
        project #(collection/occurrence-stream forms % {:module 'example.core} "" {})
        stream (project records)]
    (is (= [:inner :empty :outer] (mapv :expansion-id (:expansions stream))))
    (is (= [["node-1" "node-4"] [] ["node-0" "node-3" "node-5"]]
           (mapv :output-node-ids (:expansions stream))))
    (is (= (mapv :syntax-id forms) (mapv :id (:nodes stream))))
    (is (empty? (:expansions (project []))))))

(deftest macro-environment-binds-ordered-bodies-numeric-families-and-dependencies
  (let [macro-record (fn [identity body dependencies]
                       {:identity identity :version "1" :kind :source
                        :macro-namespace 'example :params {:fixed [] :rest nil}
                        :body [body] :dependencies dependencies
                        :build-effects #{} :uses-build-effects #{}
                        :required-build-capabilities #{}
                        :hygiene-policy :hygienic :output-contract :uniform-syntax})
        ordered-a (ordered-test-collection :map [:a 1 :b 2])
        ordered-b (ordered-test-collection :map [:b 2 :a 1])
        base-dependency (macro-record 'example/dep '(quote :a) #{})
        changed-dependency (macro-record 'example/dep '(quote :b) #{})
        main (macro-record 'example/main '(example/dep) #{'example/dep})
        a {'example/main (macro-record 'example/main ordered-a #{})}
        b {'example/main (macro-record 'example/main ordered-b #{})}
        long-number {'example/main (macro-record 'example/main [1] #{})}
        big-number {'example/main (macro-record 'example/main [1N] #{})}
        dependency-a {'example/dep base-dependency 'example/main main}
        dependency-b {'example/dep changed-dependency 'example/main main}]
    (is (not= (collection/macro-environment-sha256 a)
              (collection/macro-environment-sha256 b)))
    (is (not= (collection/macro-environment-sha256 long-number)
              (collection/macro-environment-sha256 big-number)))
    (is (not= (collection/macro-environment-sha256 dependency-a)
              (collection/macro-environment-sha256 dependency-b)))
    (is (= (collection/macro-environment-sha256 a)
           (binding [*print-meta* true *print-length* 1 *print-level* 1
                     *print-namespace-maps* true *print-dup* true]
             (collection/macro-environment-sha256 a))))))
