(ns uniform.stage2-plan-compiler
  "Compiles Stage2 Uniform instruction plans into direct Clojure functions.

  Preserves uniform.runtime execution order, tail recursion, module scoping,
  native error translation, and late var-interposition compatibility by gating
  compiled execution behind unmodified-hook verification and falling back to the
  tree-walking interpreter whenever dynamic hooks or unsupported contexts apply."
  (:require [clojure.string :as str]
            [uniform.runtime :as runtime])
  (:import [java.lang.ref ReferenceQueue WeakReference]
           [java.util ArrayList Collections IdentityHashMap]
           [java.util.concurrent ConcurrentHashMap]
           [java.util.concurrent.atomic AtomicReferenceArray]))

(def ^:dynamic *enabled*
  "Controls whether Stage2 plan compilation fast paths are used."
  true)

(def ^:private max-direct-arity 17)
(def ^:private compiler-ns (the-ns 'uniform.stage2-plan-compiler))
(def ^:private ^ConcurrentHashMap plan-cache (ConcurrentHashMap.))
(def ^:private ^ReferenceQueue plan-ref-queue (ReferenceQueue.))
(def ^:private plan-ref-buckets (Collections/synchronizedMap (IdentityHashMap.)))
(def ^:private functions-cache (atom []))
(def ^:private functions-cache-limit 16)
(def ^:private compile-stats
  (atom {:compiled 0 :precheck-fallback 0 :eval-fallback 0}))

(defn stats
  "Returns compilation counters {:compiled, :precheck-fallback, :eval-fallback}."
  []
  @compile-stats)

(defn reset-stats!
  "Resets compilation counters to zero."
  []
  (locking plan-cache
    (.clear plan-cache)
    (.clear plan-ref-buckets)
    (while (.poll plan-ref-queue))
    (reset! functions-cache []))
  (reset! compile-stats {:compiled 0 :precheck-fallback 0 :eval-fallback 0}))

(defn rt-fail-builtin!
  [ops plan callee ex]
  ((:fail-builtin-error! ops) plan callee ex))

(defn rt-unknown-local!
  [ops plan sym]
  ((:fail! ops)
   "L2-UNKNOWN-SYMBOL"
   "stage2 runtime cannot resolve local"
   {:source-span {:source (get-in plan [:source :path])}
    :symbol sym
    :remediation "Regenerate the stage2 instruction plan from a valid source module."}))

(defn rt-unknown-fn!
  [ops plan callee]
  ((:fail! ops)
   "L2-UNKNOWN-CORE-FORM"
   "stage2 runtime plan references an unknown function"
   {:source-span {:source (get-in plan [:source :path])}
    :function callee
    :remediation "Regenerate the stage2 instruction plan from source."}))

(defn rt-wrong-fn-arity!
  [ops plan callee args expected]
  ((:fail-call-arity! ops) "L2-FUNCTION-ARITY" plan callee args expected))

(defn rt-throw-illegal!
  [ops plan]
  ((:fail! ops)
   "L2-THROW-ILLEGAL"
   "seed throw instruction requires one operand instruction"
   {:source-span {:source (get-in plan [:source :path])}
    :reason :malformed-throw-instruction}))

(defn rt-println!
  [ops plan args]
  ((:validate-module-effects! ops) (:module plan))
  (println (str/join " " (map str args))))

(defn rt-external-call!
  [ops runtime plan scope instruction args-thunk]
  (let [external-authority ((:authorize-external-link ops) runtime plan instruction)
        args (args-thunk)]
    (if external-authority
      ((:execute-external-machine ops)
       runtime plan instruction external-authority args scope)
      ((:execute-function-scoped ops)
       runtime plan (:function instruction) args scope))))

(defn rt-module-call!
  [ops runtime plan scope instruction args-thunk]
  (let [{:keys [entry route]} ((:module-authorize-call! ops) plan instruction scope)
        args (args-thunk)
        callee-scope (assoc scope
                            :module-id (:module-id entry)
                            :function (:callee-function route))]
    ((:execute-function-scoped ops)
     runtime (:plan entry) (:callee-function route) args callee-scope)))

;; Builtin execution wrappers preserving exact uniform.runtime exception boundaries.

(defn rt-get2
  [ops plan c k]
  (try
    (get c k)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'get ex))))

(defn rt-get3
  [ops plan c k nf]
  (try
    (get c k nf)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'get ex))))

(defn rt-count
  [ops plan x]
  (try
    (count x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'count ex))))

(defn rt-first
  [ops plan x]
  (try
    (first x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'first ex))))

(defn rt-second
  [ops plan x]
  (try
    (second x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'second ex))))

(defn rt-rest
  [ops plan x]
  (try
    ((:normalized-rest ops) x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'rest ex))))

(defn rt-keys
  [ops plan x]
  (try
    (apply list (keys x))
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'keys ex))))

(defn rt-set
  [ops plan x]
  (try
    (set x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'set ex))))

(defn rt-vec
  [ops plan x]
  (try
    (into [] x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'vec ex))))

(defn rt-sort-by-pr-str
  [ops plan x]
  (try
    (apply list (sort-by pr-str x))
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'sort-by-pr-str ex))))

(defn rt-even?
  [ops plan x]
  (try
    (even? x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'even? ex))))

(defn rt-contains?
  [ops plan c k]
  (try
    (contains? c k)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'contains? ex))))

(defn rt-quot
  [ops plan a b]
  (try
    (quot a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'quot ex))))

(defn rt-subvec
  [ops plan v start end]
  (try
    (into [] (subvec v start end))
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'subvec ex))))

(defn rt-assoc3
  [ops plan c k v]
  (try
    (assoc c k v)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'assoc ex))))

(defn rt-assoc-n
  [ops plan args]
  (try
    (apply assoc args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'assoc ex))))

(defn rt-conj1
  [ops plan c]
  (try
    (conj c)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'conj ex))))

(defn rt-conj2
  [ops plan c x]
  (try
    (conj c x)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'conj ex))))

(defn rt-conj-n
  [ops plan args]
  (try
    (apply conj args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'conj ex))))

(defn rt-hash-map
  [ops plan args]
  (try
    (apply hash-map args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'hash-map ex))))

(defn rt-pr-str
  [ops plan args]
  (try
    ((:readable-pr-str ops) (get-in plan [:source :path]) args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'pr-str ex))))

(defn rt-eq2
  [ops plan a b]
  (try
    (= a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '= ex))))

(defn rt-eq3
  [ops plan a b c]
  (try
    (= a b c)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '= ex))))

(defn rt-eq-n
  [ops plan args]
  (try
    (apply = args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '= ex))))

(defn rt-lt2
  [ops plan a b]
  (try
    (< a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '< ex))))

(defn rt-lt-n
  [ops plan args]
  (try
    (apply < args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '< ex))))

(defn rt-gt2
  [ops plan a b]
  (try
    (> a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '> ex))))

(defn rt-gt-n
  [ops plan args]
  (try
    (apply > args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '> ex))))

(defn rt-le2
  [ops plan a b]
  (try
    (<= a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '<= ex))))

(defn rt-le-n
  [ops plan args]
  (try
    (apply <= args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '<= ex))))

(defn rt-ge2
  [ops plan a b]
  (try
    (>= a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '>= ex))))

(defn rt-ge-n
  [ops plan args]
  (try
    (apply >= args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '>= ex))))

(defn rt-add2
  [ops plan a b]
  (try
    (+ a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '+ ex))))

(defn rt-add-n
  [ops plan args]
  (try
    (apply + args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '+ ex))))

(defn rt-sub1
  [ops plan a]
  (try
    (- a)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '- ex))))

(defn rt-sub2
  [ops plan a b]
  (try
    (- a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '- ex))))

(defn rt-sub-n
  [ops plan args]
  (try
    (apply - args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '- ex))))

(defn rt-mul2
  [ops plan a b]
  (try
    (* a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '* ex))))

(defn rt-mul-n
  [ops plan args]
  (try
    (apply * args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '* ex))))

(defn rt-div1
  [ops plan a]
  (try
    (/ a)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '/ ex))))

(defn rt-div2
  [ops plan a b]
  (try
    (/ a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '/ ex))))

(defn rt-div-n
  [ops plan args]
  (try
    (apply / args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan '/ ex))))

(defn rt-str1
  [ops plan a]
  (try
    (str a)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'str ex))))

(defn rt-str2
  [ops plan a b]
  (try
    (str a b)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'str ex))))

(defn rt-str3
  [ops plan a b c]
  (try
    (str a b c)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'str ex))))

(defn rt-str-n
  [ops plan args]
  (try
    (apply str args)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan 'str ex))))

(defn rt-plan-builtin1
  [ops ^clojure.lang.IFn op-fn plan callee a0]
  (try
    (.invoke op-fn plan a0)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan callee ex))))

(defn rt-plan-builtin1-v
  [ops ^clojure.lang.IFn op-fn vpt plan callee a0]
  (try
    (.invoke op-fn vpt a0)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan callee ex))))

(defn rt-plan-builtin2
  [ops ^clojure.lang.IFn op-fn plan callee a0 a1]
  (try
    (.invoke op-fn plan a0 a1)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan callee ex))))

(defn rt-plan-builtin2-v
  [ops ^clojure.lang.IFn op-fn vpt plan callee a0 a1]
  (try
    (.invoke op-fn vpt a0 a1)
    (catch clojure.lang.ExceptionInfo ex (throw ex))
    (catch Exception ex (rt-fail-builtin! ops plan callee ex))))

(def ^:private plan-builtin-fast-arity1
  {'native-first-datum :native-first-datum
   'native-first-map :native-first-map
   'native-value-kind :native-value-kind
   'native-collection-count :native-collection-count
   'native-nonempty? :native-nonempty?
   'native-rest-list :native-rest-list
   'native-data-map-insert-missing :native-data-map-insert-missing
   'native-data-map-assoc :native-data-map-assoc
   'native-datum-list :native-datum-list
   'native-traversal-items :native-traversal-items
   'native-map-entry-list :native-map-entry-list
   'native-list-to-set :native-list-to-set
   'native-entry-list-to-map :native-entry-list-to-map
   'native-data-entry-list-to-map :native-data-entry-list-to-map
   'nonnegative-integer? :nonnegative-integer?
   'positive-integer? :positive-integer?
   'sha256-id? :sha256-id?
   'unqualified-symbol? :unqualified-symbol?
   'qualified-symbol-match-entry? :qualified-symbol-match-entry?
   'canonical-signed-integer-string? :canonical-signed-integer-string?
   'native-string-utf8-bytes :native-string-utf8-bytes
   'native-to-edn-str :native-to-edn-str
   'native-canonical-edn-str :native-canonical-edn-str
   'native-sha256-hex :native-sha256-hex
   'native-canonical-sha256-id :native-canonical-sha256-id
   'native-codepoints->string :native-codepoints->string
   'native-codepoints->keyword :native-codepoints->keyword
   'native-codepoints->symbol :native-codepoints->symbol
   'native-codepoint->char :native-codepoint->char
   'bootstrap-native-carrier-header :bootstrap-native-carrier-header})

(def ^:private plan-builtin-fast-arity2
  {'native-map-datum :native-map-datum
   'native-map-ordinal :native-map-ordinal
   'native-data-equal? :native-data-equal?
   'nth :native-vector-datum
   'native-vector-datum :native-vector-datum
   'native-vector-ordinal :native-vector-ordinal
   'native-list-prepend-vector :native-list-prepend-vector
   'scalar-id-member? :scalar-id-member?
   'exact-integer-add :exact-integer-add
   'exact-integer-subtract :exact-integer-subtract
   'exact-integer-multiply :exact-integer-multiply
   'nonnegative-integer-quotient :nonnegative-integer-quotient
   'exact-keyword-keys? :exact-keyword-keys?
   'singleton-ordinal-map? :singleton-ordinal-map?
   'bootstrap-native-identical? :bootstrap-native-identical?})

(def ^:private pure-unary-predicates
  {'symbol? 'clojure.core/symbol?
   'keyword? 'clojure.core/keyword?
   'char? 'clojure.core/char?
   'number? 'clojure.core/number?
   'seq? 'clojure.core/seq?
   'list? 'clojure.core/list?
   'vector? 'clojure.core/vector?
   'map? 'clojure.core/map?
   'set? 'clojure.core/set?
   'string? 'clojure.core/string?
   'integer? 'clojure.core/integer?
   'boolean? 'clojure.core/boolean?})

(defn- valid-recur-and-ops?
  [instructions target-arity]
  (letfn [(check-seq [insts tail? cur-arity]
            (let [n (count insts)]
              (loop [i 0]
                (if (< i n)
                  (let [inst (if (vector? insts) (nth insts i) (nth (vec insts) i))
                        last? (= (inc i) n)]
                    (if (check-inst inst (and tail? last?) cur-arity)
                      (recur (inc i))
                      false))
                  true))))
          (check-bindings [bindings]
            (and (every? symbol? (map :name bindings))
                 (every? #(check-inst (:expr %) false target-arity) bindings)))
          (check-inst [inst tail? cur-arity]
            (and (map? inst)
                 (case (:op inst)
                   (:literal :quote :local) true
                   (:vector-literal :set-literal) (check-seq (:items inst) false cur-arity)
                   :map-literal (every? #(and (check-inst (:key %) false cur-arity)
                                              (check-inst (:value %) false cur-arity))
                                        (:entries inst))
                   :println (check-seq (:args inst) false cur-arity)
                   :do (check-seq (:body inst) tail? cur-arity)
                   :if (and (check-inst (:test inst) false cur-arity)
                            (check-inst (:then inst) tail? cur-arity)
                            (check-inst (:else inst) tail? cur-arity))
                   :let (let [bindings (:bindings inst)]
                          (and (every? symbol? (map :name bindings))
                               (every? #(check-inst (:expr %) false cur-arity) bindings)
                               (check-seq (:body inst) tail? cur-arity)))
                   :loop (let [bindings (:bindings inst)
                               bnames (mapv :name bindings)]
                           (and (every? symbol? bnames)
                                (= (count bnames) (count (distinct bnames)))
                                (every? #(check-inst (:expr %) false cur-arity) bindings)
                                (check-seq (:body inst) true (count bindings))))
                   :recur (and tail?
                               (= (count (:args inst)) cur-arity)
                               (check-seq (:args inst) false cur-arity))
                   :throw (or (not (and (= #{:op :value} (set (keys inst)))
                                        (map? (:value inst))))
                              (check-inst (:value inst) false cur-arity))
                   (:builtin-call :function-call :compiler-module-call)
                   (check-seq (:args inst) false cur-arity)
                   false)))]
    (check-seq instructions true target-arity)))

(defn- add-const!
  [^ArrayList consts ^IdentityHashMap seen value]
  (let [existing (.get seen value)]
    (if (some? existing)
      (int existing)
      (let [idx (.size consts)]
        (.add consts value)
        (.put seen value idx)
        idx))))

(defn rt-aget
  ^Object [^objects arr ^long idx]
  (aget arr (int idx)))

(defn- literal-form
  [{:keys [consts const-seen consts-sym]} value]
  (cond
    (nil? value) nil
    (true? value) true
    (false? value) false
    (or (keyword? value)
        (string? value)
        (char? value)
        (instance? Long value)
        (instance? Double value))
    value
    (and (symbol? value) (nil? (meta value)))
    (list 'quote value)
    :else (list 'uniform.stage2-plan-compiler/rt-aget consts-sym (add-const! consts const-seen value))))

(defn- eval-args-then
  [ctx arg-exprs local-env body-fn]
  (if (empty? arg-exprs)
    (body-fn [])
    (let [bindings (transient [])
          arg-syms (transient [])]
      (doseq [arg-expr arg-exprs]
        (let [gs (gensym "a__")]
          (conj! bindings gs)
          (conj! bindings (arg-expr local-env))
          (conj! arg-syms gs)))
      (list 'clojure.core/let (persistent! bindings)
            (body-fn (persistent! arg-syms))))))

(defn- constant-inst?
  [inst]
  (and (map? inst)
       (let [op (:op inst)]
         (or (identical? :literal op)
             (identical? :quote op)))))

(defn- compile-builtin-call
  [ctx inst local-env emit-inst]
  (let [{:keys [ops-sym pl-sym rt-sym sc-sym]} ctx
        callee (:function inst)
        args (:args inst)
        arg-count (count args)
        arg-thunks (mapv (fn [a] (fn [env] (emit-inst a env false))) args)]
    (cond
      (contains? inst :compiler-internal-caller)
      (let [inst-expr (literal-form ctx inst)]
        (eval-args-then ctx arg-thunks local-env
                        (fn [asyms]
                          (list (list :invoke-compiler-internal-builtin ops-sym)
                                rt-sym pl-sym inst-expr asyms sc-sym))))

      (= 'build-read-declared-input callee)
      (let [inst-expr (literal-form ctx inst)]
        (eval-args-then ctx arg-thunks local-env
                        (fn [asyms]
                          (list (list :invoke-builtin ops-sym)
                                rt-sym pl-sym (list 'quote callee) asyms inst-expr sc-sym))))

      (and (= 1 arg-count) (contains? pure-unary-predicates callee))
      (let [pred (get pure-unary-predicates callee)
            a0 (emit-inst (nth args 0) local-env false)]
        (list pred a0))

      (= 'vector callee)
      (eval-args-then ctx arg-thunks local-env (fn [asyms] (vec asyms)))

      (= 'list callee)
      (eval-args-then ctx arg-thunks local-env (fn [asyms] (apply list 'clojure.core/list asyms)))

      (and (:native-plan? ctx)
           (= 'native-first-datum callee)
           (= 1 arg-count)
           (let [a0 (nth args 0)]
             (or (and (identical? :vector-literal (:op a0))
                      (= 1 (count (:items a0))))
                 (and (identical? :builtin-call (:op a0))
                      (= 'vector (:function a0))
                      (= 1 (count (:args a0)))
                      (not (contains? a0 :compiler-internal-caller)))
                 (and (constant-inst? a0)
                      (identical? clojure.lang.PersistentVector (class (:value a0)))
                      (= 1 (.count ^clojure.lang.PersistentVector (:value a0)))
                      (nil? (meta (:value a0)))))))
      (let [a0 (nth args 0)]
        (cond
          (identical? :vector-literal (:op a0))
          (emit-inst (nth (:items a0) 0) local-env false)
          (identical? :builtin-call (:op a0))
          (emit-inst (nth (:args a0) 0) local-env false)
          :else
          (let [^clojure.lang.PersistentVector v (:value a0)]
            (literal-form ctx (.nth v 0)))))

      :else
      (let [fast-form
            (fn [asyms]
              (case callee
                get (case arg-count
                      2 (list 'uniform.stage2-plan-compiler/rt-get2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                      3 (list 'uniform.stage2-plan-compiler/rt-get3 ops-sym pl-sym (nth asyms 0) (nth asyms 1) (nth asyms 2))
                      nil)
                count (when (= 1 arg-count)
                        (list 'uniform.stage2-plan-compiler/rt-count ops-sym pl-sym (nth asyms 0)))
                first (when (= 1 arg-count)
                        (list 'uniform.stage2-plan-compiler/rt-first ops-sym pl-sym (nth asyms 0)))
                second (when (= 1 arg-count)
                         (list 'uniform.stage2-plan-compiler/rt-second ops-sym pl-sym (nth asyms 0)))
                rest (when (= 1 arg-count)
                       (list 'uniform.stage2-plan-compiler/rt-rest ops-sym pl-sym (nth asyms 0)))
                keys (when (= 1 arg-count)
                       (list 'uniform.stage2-plan-compiler/rt-keys ops-sym pl-sym (nth asyms 0)))
                set (when (= 1 arg-count)
                      (list 'uniform.stage2-plan-compiler/rt-set ops-sym pl-sym (nth asyms 0)))
                vec (when (= 1 arg-count)
                      (list 'uniform.stage2-plan-compiler/rt-vec ops-sym pl-sym (nth asyms 0)))
                sort-by-pr-str (when (= 1 arg-count)
                                 (list 'uniform.stage2-plan-compiler/rt-sort-by-pr-str ops-sym pl-sym (nth asyms 0)))
                even? (when (= 1 arg-count)
                        (list 'uniform.stage2-plan-compiler/rt-even? ops-sym pl-sym (nth asyms 0)))
                contains? (when (= 2 arg-count)
                            (list 'uniform.stage2-plan-compiler/rt-contains? ops-sym pl-sym (nth asyms 0) (nth asyms 1)))
                quot (when (= 2 arg-count)
                       (list 'uniform.stage2-plan-compiler/rt-quot ops-sym pl-sym (nth asyms 0) (nth asyms 1)))
                subvec (when (= 3 arg-count)
                         (list 'uniform.stage2-plan-compiler/rt-subvec ops-sym pl-sym (nth asyms 0) (nth asyms 1) (nth asyms 2)))
                assoc (cond
                        (= 3 arg-count) (list 'uniform.stage2-plan-compiler/rt-assoc3 ops-sym pl-sym (nth asyms 0) (nth asyms 1) (nth asyms 2))
                        (and (>= arg-count 3) (odd? arg-count)) (list 'uniform.stage2-plan-compiler/rt-assoc-n ops-sym pl-sym asyms)
                        :else nil)
                conj (case arg-count
                       0 nil
                       1 (list 'uniform.stage2-plan-compiler/rt-conj1 ops-sym pl-sym (nth asyms 0))
                       2 (list 'uniform.stage2-plan-compiler/rt-conj2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                       (list 'uniform.stage2-plan-compiler/rt-conj-n ops-sym pl-sym asyms))
                hash-map (when (even? arg-count)
                           (if (zero? arg-count)
                             {}
                             (list 'uniform.stage2-plan-compiler/rt-hash-map ops-sym pl-sym asyms)))
                pr-str (list 'uniform.stage2-plan-compiler/rt-pr-str ops-sym pl-sym asyms)
                = (case arg-count
                    0 nil
                    1 true
                    2 (list 'uniform.stage2-plan-compiler/rt-eq2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    3 (list 'uniform.stage2-plan-compiler/rt-eq3 ops-sym pl-sym (nth asyms 0) (nth asyms 1) (nth asyms 2))
                    (list 'uniform.stage2-plan-compiler/rt-eq-n ops-sym pl-sym asyms))
                < (cond
                    (= 2 arg-count) (list 'uniform.stage2-plan-compiler/rt-lt2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (> arg-count 2) (list 'uniform.stage2-plan-compiler/rt-lt-n ops-sym pl-sym asyms)
                    :else nil)
                > (cond
                    (= 2 arg-count) (list 'uniform.stage2-plan-compiler/rt-gt2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (> arg-count 2) (list 'uniform.stage2-plan-compiler/rt-gt-n ops-sym pl-sym asyms)
                    :else nil)
                <= (cond
                     (= 2 arg-count) (list 'uniform.stage2-plan-compiler/rt-le2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                     (> arg-count 2) (list 'uniform.stage2-plan-compiler/rt-le-n ops-sym pl-sym asyms)
                     :else nil)
                >= (cond
                     (= 2 arg-count) (list 'uniform.stage2-plan-compiler/rt-ge2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                     (> arg-count 2) (list 'uniform.stage2-plan-compiler/rt-ge-n ops-sym pl-sym asyms)
                     :else nil)
                + (case arg-count
                    0 0
                    1 (nth asyms 0)
                    2 (list 'uniform.stage2-plan-compiler/rt-add2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (list 'uniform.stage2-plan-compiler/rt-add-n ops-sym pl-sym asyms))
                - (case arg-count
                    0 nil
                    1 (list 'uniform.stage2-plan-compiler/rt-sub1 ops-sym pl-sym (nth asyms 0))
                    2 (list 'uniform.stage2-plan-compiler/rt-sub2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (list 'uniform.stage2-plan-compiler/rt-sub-n ops-sym pl-sym asyms))
                * (case arg-count
                    0 1
                    1 (nth asyms 0)
                    2 (list 'uniform.stage2-plan-compiler/rt-mul2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (list 'uniform.stage2-plan-compiler/rt-mul-n ops-sym pl-sym asyms))
                / (case arg-count
                    0 nil
                    1 (list 'uniform.stage2-plan-compiler/rt-div1 ops-sym pl-sym (nth asyms 0))
                    2 (list 'uniform.stage2-plan-compiler/rt-div2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                    (list 'uniform.stage2-plan-compiler/rt-div-n ops-sym pl-sym asyms))
                str (case arg-count
                      0 ""
                      1 (list 'uniform.stage2-plan-compiler/rt-str1 ops-sym pl-sym (nth asyms 0))
                      2 (list 'uniform.stage2-plan-compiler/rt-str2 ops-sym pl-sym (nth asyms 0) (nth asyms 1))
                      3 (list 'uniform.stage2-plan-compiler/rt-str3 ops-sym pl-sym (nth asyms 0) (nth asyms 1) (nth asyms 2))
                      (list 'uniform.stage2-plan-compiler/rt-str-n ops-sym pl-sym asyms))
                (cond
                  (= 1 arg-count)
                  (when-let [op-key (get plan-builtin-fast-arity1 callee)]
                    (let [op-fn-sym (or (get @(:used-op-syms ctx) op-key)
                                        (let [s (with-meta (gensym (str "op_" (name op-key) "__"))
                                                           {:tag 'clojure.lang.IFn})]
                                          (swap! (:used-op-syms ctx) assoc op-key s)
                                          s))]
                      (if (:vpt? ctx)
                        (let [vpt-sym (or (get @(:used-op-syms ctx) :verified-native-plan-token)
                                          (let [s (gensym "vpt__")]
                                            (swap! (:used-op-syms ctx) assoc :verified-native-plan-token s)
                                            s))]
                          (list 'uniform.stage2-plan-compiler/rt-plan-builtin1-v
                                ops-sym op-fn-sym vpt-sym pl-sym (list 'quote callee) (nth asyms 0)))
                        (list 'uniform.stage2-plan-compiler/rt-plan-builtin1
                              ops-sym op-fn-sym pl-sym (list 'quote callee) (nth asyms 0)))))
                  (= 2 arg-count)
                  (when-let [op-key (get plan-builtin-fast-arity2 callee)]
                    (let [op-fn-sym (or (get @(:used-op-syms ctx) op-key)
                                        (let [s (with-meta (gensym (str "op_" (name op-key) "__"))
                                                           {:tag 'clojure.lang.IFn})]
                                          (swap! (:used-op-syms ctx) assoc op-key s)
                                          s))]
                      (if (:vpt? ctx)
                        (let [vpt-sym (or (get @(:used-op-syms ctx) :verified-native-plan-token)
                                          (let [s (gensym "vpt__")]
                                            (swap! (:used-op-syms ctx) assoc :verified-native-plan-token s)
                                            s))]
                          (list 'uniform.stage2-plan-compiler/rt-plan-builtin2-v
                                ops-sym op-fn-sym vpt-sym pl-sym (list 'quote callee) (nth asyms 0) (nth asyms 1)))
                        (list 'uniform.stage2-plan-compiler/rt-plan-builtin2
                              ops-sym op-fn-sym pl-sym (list 'quote callee) (nth asyms 0) (nth asyms 1)))))
                  :else nil)))
            inst-expr (literal-form ctx inst)
            callee-expr (literal-form ctx callee)]
        (eval-args-then ctx arg-thunks local-env
                        (fn [asyms]
                          (or (fast-form asyms)
                              (list (list :invoke-builtin ops-sym)
                                    rt-sym pl-sym callee-expr asyms inst-expr sc-sym))))))))

(defn- compile-function-call
  [ctx inst local-env emit-inst]
  (let [{:keys [ops-sym fns-sym rt-sym pl-sym sc-sym fn-indices fn-arities]} ctx
        callee (:function inst)
        args (:args inst)
        arg-thunks (mapv (fn [a] (fn [env] (emit-inst a env false))) args)]
    (cond
      (contains? inst :external-link)
      (let [inst-expr (literal-form ctx inst)]
        (list 'uniform.stage2-plan-compiler/rt-external-call!
              ops-sym rt-sym pl-sym sc-sym inst-expr
              (list 'clojure.core/fn []
                    (eval-args-then ctx arg-thunks local-env identity))))

      (contains? fn-indices callee)
      (let [idx (get fn-indices callee)
            expected-arity (get fn-arities callee)
            actual-arity (count args)
            callee-expr (literal-form ctx callee)]
        (eval-args-then
         ctx arg-thunks local-env
         (fn [asyms]
           (if (= actual-arity expected-arity)
             (let [target-fn (list 'uniform.stage2-plan-compiler/rt-aget fns-sym idx)
                   next-scope (list 'if sc-sym
                                    (list 'clojure.core/assoc sc-sym :function callee-expr)
                                    nil)]
               (if (<= expected-arity max-direct-arity)
                 (apply list target-fn rt-sym pl-sym next-scope asyms)
                 (list target-fn rt-sym pl-sym next-scope asyms)))
             (list (list :execute-function-scoped ops-sym)
                   rt-sym pl-sym callee-expr asyms sc-sym)))))

      :else
      (let [callee-expr (literal-form ctx callee)]
        (eval-args-then ctx arg-thunks local-env
                        (fn [asyms]
                          (list (list :execute-function-scoped ops-sym)
                                rt-sym pl-sym callee-expr asyms sc-sym)))))))

(defn- compile-instruction
  [ctx inst local-env recur-kind]
  (let [{:keys [ops-sym pl-sym rt-sym sc-sym]} ctx
        emit-seq
        (fn [insts env rkind]
          (let [n (count insts)]
            (cond
              (zero? n) nil
              (= 1 n) (compile-instruction ctx (nth insts 0) env rkind)
              :else
              (let [forms (map-indexed
                           (fn [i child]
                             (compile-instruction ctx child env
                                                  (when (= (inc i) n) rkind)))
                           insts)]
                (apply list 'do forms)))))
        emit-inst (fn [child env rkind]
                    (compile-instruction ctx child env rkind))]
    (case (:op inst)
      (:literal :quote)
      (literal-form ctx (:value inst))

      :local
      (let [name (:name inst)]
        (if-let [gs (get local-env name)]
          gs
          (list 'uniform.stage2-plan-compiler/rt-unknown-local!
                ops-sym pl-sym (literal-form ctx name))))

      :vector-literal
      (let [items (:items inst)]
        (if (and (seq items) (every? constant-inst? items))
          (literal-form ctx (mapv :value items))
          (mapv #(emit-inst % local-env nil) items)))

      :set-literal
      (let [items (:items inst)]
        (if (every? constant-inst? items)
          (literal-form ctx (set (map :value items)))
          (list 'clojure.core/set (mapv #(emit-inst % local-env nil) items))))

      :map-literal
      (let [entries (:entries inst)
            n (count entries)]
        (cond
          (zero? n) {}
          (every? #(and (constant-inst? (:key %)) (constant-inst? (:value %))) entries)
          (literal-form ctx (reduce (fn [m {:keys [key value]}]
                                      (assoc m (:value key) (:value value)))
                                    {} entries))
          (<= n 8)
          (let [bindings (transient [])
                assoc-args (transient [{}])]
            (doseq [{:keys [key value]} entries]
              (let [ks (gensym "mk__")
                    vs (gensym "mv__")]
                (conj! bindings ks)
                (conj! bindings (emit-inst key local-env nil))
                (conj! bindings vs)
                (conj! bindings (emit-inst value local-env nil))
                (conj! assoc-args ks)
                (conj! assoc-args vs)))
            (list 'clojure.core/let (persistent! bindings)
                  (apply list 'clojure.core/assoc (persistent! assoc-args))))
          :else
          (let [m-sym (gensym "tm__")
                steps (mapcat (fn [{:keys [key value]}]
                                (let [ks (gensym "mk__")
                                      vs (gensym "mv__")]
                                  [ks (emit-inst key local-env nil)
                                   vs (emit-inst value local-env nil)
                                   m-sym (list 'clojure.core/assoc! m-sym ks vs)]))
                              entries)]
            (list 'clojure.core/let
                  (into [m-sym (list 'clojure.core/transient {})] steps)
                  (list 'clojure.core/persistent! m-sym)))))

      :println
      (let [args (:args inst)
            thunks (mapv (fn [a] (fn [env] (emit-inst a env nil))) args)]
        (eval-args-then ctx thunks local-env
                        (fn [asyms]
                          (list 'uniform.stage2-plan-compiler/rt-println!
                                ops-sym pl-sym asyms))))

      :do
      (emit-seq (:body inst) local-env recur-kind)

      :if
      (list 'if
            (emit-inst (:test inst) local-env nil)
            (emit-inst (:then inst) local-env recur-kind)
            (emit-inst (:else inst) local-env recur-kind))

      :let
      (let [bindings (:bindings inst)]
        (loop [i 0
               env local-env
               forms (transient [])]
          (if (< i (count bindings))
            (let [{:keys [name expr]} (nth bindings i)
                  gs (gensym "v__")]
              (conj! forms gs)
              (conj! forms (emit-inst expr env nil))
              (recur (inc i) (assoc env name gs) forms))
            (let [body-form (emit-seq (:body inst) env recur-kind)
                  bvec (persistent! forms)]
              (if (empty? bvec)
                body-form
                (list 'clojure.core/let bvec body-form))))))

      :loop
      (let [bindings (:bindings inst)
            pre-let (transient [])
            loop-vec (transient [])
            loop-syms (transient [])]
        (loop [i 0
               init-env local-env
               loop-env local-env]
          (if (< i (count bindings))
            (let [{:keys [name expr]} (nth bindings i)
                  init-gs (gensym "li__")
                  loop-gs (gensym "lp__")]
              (conj! pre-let init-gs)
              (conj! pre-let (emit-inst expr init-env nil))
              (conj! loop-vec loop-gs)
              (conj! loop-vec init-gs)
              (recur (inc i)
                     (assoc init-env name init-gs)
                     (assoc loop-env name loop-gs)))
            (let [body-form (emit-seq (:body inst) loop-env :loop)
                  pre-vec (persistent! pre-let)
                  lp-vec (persistent! loop-vec)]
              (if (empty? pre-vec)
                (list 'clojure.core/loop lp-vec body-form)
                (list 'clojure.core/let pre-vec
                      (list 'clojure.core/loop lp-vec body-form)))))))

      :recur
      (let [args (:args inst)
            thunks (mapv (fn [a] (fn [env] (emit-inst a env nil))) args)]
        (eval-args-then ctx thunks local-env
                        (fn [asyms]
                          (case recur-kind
                            :fn (if (:vector-params? ctx)
                                  (list 'recur rt-sym pl-sym sc-sym asyms)
                                  (apply list 'recur rt-sym pl-sym sc-sym asyms))
                            :loop (apply list 'recur asyms)))))

      :throw
      (if (and (= #{:op :value} (set (keys inst))) (map? (:value inst)))
        (list (list :source-throw! ops-sym)
              pl-sym
              (emit-inst (:value inst) local-env nil))
        (list 'uniform.stage2-plan-compiler/rt-throw-illegal! ops-sym pl-sym))

      :builtin-call
      (compile-builtin-call ctx inst local-env emit-inst)

      :function-call
      (compile-function-call ctx inst local-env emit-inst)

      :compiler-module-call
      (let [inst-expr (literal-form ctx inst)
            thunks (mapv (fn [a] (fn [env] (emit-inst a env nil))) (:args inst))]
        (list 'uniform.stage2-plan-compiler/rt-module-call!
              ops-sym rt-sym pl-sym sc-sym inst-expr
              (list 'clojure.core/fn []
                    (eval-args-then ctx thunks local-env identity)))))))

(defn- make-interpreter-wrapper
  [fallback-fn fname direct-arity?]
  (if direct-arity?
    (fn
      ([rt pl sc] (fallback-fn rt pl fname [] sc))
      ([rt pl sc a0] (fallback-fn rt pl fname [a0] sc))
      ([rt pl sc a0 a1] (fallback-fn rt pl fname [a0 a1] sc))
      ([rt pl sc a0 a1 a2] (fallback-fn rt pl fname [a0 a1 a2] sc))
      ([rt pl sc a0 a1 a2 a3] (fallback-fn rt pl fname [a0 a1 a2 a3] sc))
      ([rt pl sc a0 a1 a2 a3 a4] (fallback-fn rt pl fname [a0 a1 a2 a3 a4] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15] sc))
      ([rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15 a16] (fallback-fn rt pl fname [a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15 a16] sc)))
    (fn [rt pl sc args-vec]
      (fallback-fn rt pl fname args-vec sc))))

(defn- native-meta-jvm-plan?
  [plan]
  (let [module (:module plan)]
    (and (true? (:compiler-artifact-plan? plan))
         (identical? :uniform/stage2-compiler-artifact-plan (:kind plan))
         (identical? :meta (:profile module))
         (identical? :jvm (:target module)))))

(defn- compile-single-function
  [record ops fname definition]
  (let [params (:params definition)
        instructions (:instructions definition)
        arity (if (vector? params) (count params) -1)
        direct? (<= arity max-direct-arity)
        fallback-fn (:interpreter-fn ops)]
    (if-not (and (vector? params)
                 (every? symbol? params)
                 (= arity (count (distinct params)))
                 (or (vector? instructions) (sequential? instructions))
                 (valid-recur-and-ops? instructions arity))
      (do
        (swap! compile-stats update :precheck-fallback inc)
        (make-interpreter-wrapper fallback-fn fname direct?))
      (let [ops-sym (gensym "ops__")
            fns-sym (with-meta (gensym "fns__") {:tag 'objects})
            consts-sym (with-meta (gensym "consts__") {:tag 'objects})
            rt-sym (gensym "rt__")
            pl-sym (gensym "pl__")
            sc-sym (gensym "sc__")
            consts (ArrayList.)
            const-seen (IdentityHashMap.)
            used-op-syms (atom {})
            ctx {:ops-sym ops-sym
                 :fns-sym fns-sym
                 :consts-sym consts-sym
                 :rt-sym rt-sym
                 :pl-sym pl-sym
                 :sc-sym sc-sym
                 :consts consts
                 :const-seen const-seen
                 :used-op-syms used-op-syms
                 :fn-indices (:fn-indices record)
                 :fn-arities (:fn-arities record)
                 :native-plan? (:native-plan? record)
                 :vpt? (boolean (and (:native-plan? record)
                                     (some? (:verified-native-plan-token ops))))
                 :vector-params? (not direct?)}
            param-syms (mapv (fn [_] (gensym "p__")) params)
            local-env (zipmap params param-syms)
            inst-vec (if (vector? instructions) instructions (vec instructions))
            n-inst (count inst-vec)
            body-expr (cond
                        (zero? n-inst) nil
                        (= 1 n-inst) (compile-instruction ctx (nth inst-vec 0) local-env :fn)
                        :else (apply list 'do
                                     (map-indexed
                                      (fn [i child]
                                        (compile-instruction ctx child local-env
                                                             (when (= (inc i) n-inst) :fn)))
                                      inst-vec)))
            inner-fn (if direct?
                       (list 'clojure.core/fn
                             (into [rt-sym pl-sym sc-sym] param-syms)
                             body-expr)
                       (let [av-sym (gensym "args__")
                             destructure (into []
                                               (mapcat (fn [i ps]
                                                         [ps (list 'clojure.core/nth av-sym i)])
                                                       (range) param-syms))]
                         (list 'clojure.core/fn
                               [rt-sym pl-sym sc-sym av-sym]
                               (list 'clojure.core/let destructure body-expr))))
            op-bindings @used-op-syms
            wrapped-inner (if (seq op-bindings)
                            (list 'clojure.core/let
                                  (into []
                                        (mapcat (fn [[op-key sym]]
                                                  [sym (list 'clojure.core/get ops-sym op-key)])
                                                op-bindings))
                                  inner-fn)
                            inner-fn)
            fn-form (list 'clojure.core/fn
                          [ops-sym fns-sym consts-sym]
                          wrapped-inner)]
        (try
          (let [factory (binding [*ns* compiler-ns] (eval fn-form))
                compiled (factory ops (:fns record) (.toArray consts))]
            (swap! compile-stats update :compiled inc)
            compiled)
          (catch Throwable _
            (swap! compile-stats update :eval-fallback inc)
            (make-interpreter-wrapper fallback-fn fname direct?)))))))

(defn- ensure-compiled-slot!
  [record ops idx]
  (let [^objects fns (:fns record)
        ^AtomicReferenceArray compiled (:compiled record)]
    (or (.get compiled idx)
        (locking compiled
          (or (.get compiled idx)
              (let [fname (nth (:fn-names record) idx)
                    definition (get (:functions record) fname)
                    f (compile-single-function record ops fname definition)]
                (aset fns idx f)
                (.set compiled idx f)
                f))))))

(defn- make-lazy-trampoline
  [record ops idx arity]
  (if (> arity max-direct-arity)
    (fn [rt pl sc args-vec]
      ((ensure-compiled-slot! record ops idx) rt pl sc args-vec))
    (case (int arity)
      0 (fn [rt pl sc] ((ensure-compiled-slot! record ops idx) rt pl sc))
      1 (fn [rt pl sc a0] ((ensure-compiled-slot! record ops idx) rt pl sc a0))
      2 (fn [rt pl sc a0 a1] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1))
      3 (fn [rt pl sc a0 a1 a2] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2))
      4 (fn [rt pl sc a0 a1 a2 a3] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3))
      5 (fn [rt pl sc a0 a1 a2 a3 a4] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4))
      6 (fn [rt pl sc a0 a1 a2 a3 a4 a5] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5))
      7 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6))
      8 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7))
      9 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8))
      10 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9))
      11 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10))
      12 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11))
      13 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12))
      14 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13))
      15 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14))
      16 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15))
      17 (fn [rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15 a16] ((ensure-compiled-slot! record ops idx) rt pl sc a0 a1 a2 a3 a4 a5 a6 a7 a8 a9 a10 a11 a12 a13 a14 a15 a16)))))

(defn- build-compiled-plan
  [plan ops]
  (let [functions (:functions plan)
        fn-names (vec (keys functions))
        n (count fn-names)
        fn-indices (zipmap fn-names (range n))
        fn-arities (into {} (map (fn [fname]
                                   (let [params (:params (get functions fname))]
                                     [fname (if (vector? params) (count params) -1)]))
                                 fn-names))
        ^objects fns (object-array n)
        compiled (AtomicReferenceArray. n)
        record {:plan-ref (WeakReference. plan)
                :ops ops
                :native-plan? (boolean (native-meta-jvm-plan? plan))
                :functions functions
                :fn-names fn-names
                :fn-indices fn-indices
                :fn-arities fn-arities
                :fns fns
                :compiled compiled}]
    (dotimes [i n]
      (let [fname (nth fn-names i)
            arity (get fn-arities fname)]
        (aset fns i (make-lazy-trampoline record ops i arity))))
    record))

(defn- exact-scalar-map-key?
  [k]
  (let [c (class k)]
    (or (nil? k)
        (identical? clojure.lang.Keyword c)
        (identical? String c)
        (identical? Long c)
        (identical? Boolean c)
        (and (identical? clojure.lang.Symbol c)
             (nil? (.meta ^clojure.lang.IObj k))))))

(defn- exact-plan-value-equal?
  [a b]
  (if (identical? a b)
    true
    (if (or (nil? a) (nil? b))
      false
      (let [ca (class a)]
        (when (identical? ca (class b))
          (when (or (not (instance? clojure.lang.IObj a))
                    (exact-plan-value-equal? (.meta ^clojure.lang.IObj a)
                                             (.meta ^clojure.lang.IObj b)))
            (cond
              (identical? clojure.lang.PersistentVector ca)
              (let [^clojure.lang.PersistentVector va a
                    ^clojure.lang.PersistentVector vb b
                    n (.count va)]
                (when (= n (.count vb))
                  (loop [i 0]
                    (if (< i n)
                      (if (exact-plan-value-equal? (.nth va i) (.nth vb i))
                        (recur (inc i))
                        false)
                      true))))

              (or (identical? clojure.lang.PersistentList ca)
                  (identical? clojure.lang.Cons ca)
                  (identical? (class clojure.lang.PersistentList/EMPTY) ca))
              (loop [sa (seq a) sb (seq b)]
                (cond
                  (and (nil? sa) (nil? sb)) true
                  (or (nil? sa) (nil? sb)) false
                  (exact-plan-value-equal? (first sa) (first sb))
                  (recur (next sa) (next sb))
                  :else false))

              (map? a)
              (let [n (count a)]
                (when (= n (count b))
                  (let [it (.iterator ^Iterable a)]
                    (loop []
                      (if (.hasNext it)
                        (let [^java.util.Map$Entry e (.next it)
                              k (.getKey e)]
                          (if (exact-scalar-map-key? k)
                            (if-let [other (find b k)]
                              (if (and (identical? (class k) (class (key other)))
                                       (exact-plan-value-equal? (.getValue e) (val other)))
                                (recur)
                                false)
                              false)
                            false))
                        true)))))

              (set? a)
              (let [n (count a)]
                (when (= n (count b))
                  (let [it (.iterator ^Iterable a)]
                    (loop []
                      (if (.hasNext it)
                        (let [elem (.next it)]
                          (if (and (exact-scalar-map-key? elem)
                                   (contains? b elem))
                            (recur)
                            false))
                        true)))))

              (identical? Double ca)
              (= (Double/doubleToRawLongBits (.doubleValue ^Double a))
                 (Double/doubleToRawLongBits (.doubleValue ^Double b)))

              (identical? Float ca)
              (= (Float/floatToRawIntBits (.floatValue ^Float a))
                 (Float/floatToRawIntBits (.floatValue ^Float b)))

              (identical? java.math.BigDecimal ca)
              (.equals ^java.math.BigDecimal a b)

              (or (identical? clojure.lang.Keyword ca)
                  (identical? clojure.lang.Symbol ca)
                  (identical? String ca)
                  (identical? Long ca)
                  (identical? Integer ca)
                  (identical? Short ca)
                  (identical? Byte ca)
                  (identical? Boolean ca)
                  (identical? Character ca)
                  (identical? clojure.lang.BigInt ca)
                  (identical? java.math.BigInteger ca)
                  (identical? clojure.lang.Ratio ca))
              (= a b)

              :else false)))))))

(defn- matching-cached-functions
  [plan ops]
  (when (and (true? (:compiler-artifact-plan? plan))
             (map? (:functions plan)))
    (let [functions (:functions plan)
          fn-names (vec (keys functions))
          native-plan? (boolean (native-meta-jvm-plan? plan))]
      (some (fn [entry]
              (when (and (identical? ops (:ops entry))
                         (= native-plan? (:native-plan? entry))
                         (= (:fn-names entry) fn-names)
                         (exact-plan-value-equal? (:functions entry) functions))
                entry))
            @functions-cache))))

(defn- remember-cached-functions!
  [record]
  (swap! functions-cache
         (fn [entries]
           (let [trimmed (if (>= (count entries) functions-cache-limit)
                           (into [] (subvec entries 1))
                           entries)]
             (conj trimmed record)))))

(defn- purge-cleared-plan-refs!
  []
  (loop []
    (when-let [dead-ref (.poll plan-ref-queue)]
      (when-let [dead-ihc (.remove plan-ref-buckets dead-ref)]
        (when-let [bucket (.get plan-cache dead-ihc)]
          (let [live (filterv #(and (not (identical? dead-ref (:plan-ref %)))
                                    (some? (.get ^WeakReference (:plan-ref %))))
                              bucket)]
            (if (seq live)
              (.put plan-cache dead-ihc live)
              (.remove plan-cache dead-ihc)))))
      (recur))))

(defn- cached-compiled-plan
  [plan ops]
  (let [ihc (Integer/valueOf (System/identityHashCode plan))
        bucket (.get plan-cache ihc)
        hit (when bucket
              (some (fn [entry]
                      (when (identical? (.get ^WeakReference (:plan-ref entry)) plan)
                        entry))
                    bucket))]
    (or hit
        (locking plan-cache
          (purge-cleared-plan-refs!)
          (let [bucket2 (.get plan-cache ihc)
                hit2 (when bucket2
                       (some (fn [entry]
                               (when (identical? (.get ^WeakReference (:plan-ref entry)) plan)
                                 entry))
                             bucket2))]
            (or hit2
                (let [plan-ref (WeakReference. plan plan-ref-queue)
                      shared (matching-cached-functions plan ops)
                      record (if shared
                               (assoc shared :plan-ref plan-ref)
                               (assoc (doto (build-compiled-plan plan ops)
                                        (remember-cached-functions!))
                                      :plan-ref plan-ref))
                      live (filterv #(some? (.get ^WeakReference (:plan-ref %))) (or bucket2 []))]
                  (.put plan-ref-buckets plan-ref ihc)
                  (.put plan-cache ihc (conj live record))
                  record)))))))

(defn- invoke-slot
  [f rt pl sc args]
  (let [arity (count args)]
    (if (> arity max-direct-arity)
      (f rt pl sc (vec args))
      (case (int arity)
        0 (f rt pl sc)
        1 (f rt pl sc (nth args 0))
        2 (f rt pl sc (nth args 0) (nth args 1))
        3 (f rt pl sc (nth args 0) (nth args 1) (nth args 2))
        4 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3))
        5 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4))
        6 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5))
        7 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6))
        8 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7))
        9 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8))
        10 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9))
        11 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10))
        12 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11))
        13 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11) (nth args 12))
        14 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11) (nth args 12) (nth args 13))
        15 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11) (nth args 12) (nth args 13) (nth args 14))
        16 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11) (nth args 12) (nth args 13) (nth args 14) (nth args 15))
        17 (f rt pl sc (nth args 0) (nth args 1) (nth args 2) (nth args 3) (nth args 4) (nth args 5) (nth args 6) (nth args 7) (nth args 8) (nth args 9) (nth args 10) (nth args 11) (nth args 12) (nth args 13) (nth args 14) (nth args 15) (nth args 16))))))

(defn try-execute-function-scoped
  "Executes callee in plan via compiled Clojure functions when hooks are unmodified
  and scoping allows; otherwise delegates to fallback-fn."
  [runtime plan callee args public-invocation-scope ops fallback-fn]
  (if (and *enabled*
           ((:hooks-unmodified? ops))
           (not (:runtime-artifact-plan runtime))
           (map? plan)
           (map? (:functions plan))
           (or (nil? public-invocation-scope)
               ((:module-scope? ops) public-invocation-scope)))
    (let [scoped (when (some? public-invocation-scope)
                   ((:native-scope! ops) public-invocation-scope)
                   ((:module-entry-scope! ops) plan callee args public-invocation-scope))
          definition (get-in plan [:functions callee])]
      (when-not definition
        (rt-unknown-fn! ops plan callee))
      (let [params (:params definition)]
        (when-not (= (count params) (count args))
          (rt-wrong-fn-arity! ops plan callee args (count params)))
        (let [record (cached-compiled-plan plan ops)
              idx (get (:fn-indices record) callee)
              f (ensure-compiled-slot! record ops idx)]
          (invoke-slot f runtime plan scoped args))))
    (fallback-fn)))
