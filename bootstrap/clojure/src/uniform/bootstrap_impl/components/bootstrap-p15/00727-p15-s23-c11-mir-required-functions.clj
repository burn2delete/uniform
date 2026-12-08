

(def p15-s23-c11-mir-required-functions
  {'c11-build-target-independent-mir
   {:arity 1 :params ['checked-core]}
   'verify-c11-mir-module
   {:arity 1 :params ['mir-module]}
   'c11-build-linear-mir
   {:arity 3 :params ['checked-core 'nodes 'return-value-id]}
   'c11-build-conditional-mir
   {:arity 4 :params ['checked-core 'nodes 'if-node 'return-value-id]}
   'c11-build-operation
   {:arity 3 :params ['checked-core 'node 'block-id]}
   'c11-constant-payload
   {:arity 1 :params ['node]}
   'c11-build-data-flow
   {:arity 10
    :params ['nodes 'if-id 'then-ids 'else-ids 'downstream-ids
             'entry-id 'then-id 'else-id 'join-id 'result]}
   'c11-build-data-flow-for-operands
   {:arity 5
    :params ['operands 'consumer 'consumer-block 'operand-index 'result]}
   'c11-build-definitions
   {:arity 10
    :params ['nodes 'if-id 'then-ids 'else-ids 'downstream-ids
             'entry-id 'then-id 'else-id 'join-id 'result]}
   'c11-build-values
   {:arity 6
    :params ['checked-core 'nodes 'data-flow 'definitions
             'terminator-uses 'result]}
   'c11-build-runtime-check-table
   {:arity 3 :params ['checked-core 'nodes 'result]}
   'c11-build-runtime-check-operation
   {:arity 3 :params ['checked-core 'node 'block-id]}
   'c11-runtime-check-operation-id
   {:arity 1 :params ['check]}
   'c11-runtime-check-token-id
   {:arity 1 :params ['check]}
   'c11-runtime-check-fact-id
   {:arity 2 :params ['check 'fact-kind]}
   'c11-runtime-check-fact-record
   {:arity 3 :params ['checked-core 'node 'fact-kind]}
   'c11-add-runtime-check-facts
   {:arity 4 :params ['checked-core 'nodes 'fact-kind 'result]}
   'c11-operation-operands
   {:arity 1 :params ['node]}
   'c11-build-fact-table-by-id
   {:arity 5
    :params ['nodes 'source-table 'id-field 'generated-suffix 'result]}
   'c11-build-data-flow-for-node
   {:arity 4 :params ['node 'consumer-block 'check-block 'result]}
   'c11-build-profile-target-table
   {:arity 3 :params ['checked-core 'nodes 'result]}
   'c11-build-capability-proof-table
   {:arity 2 :params ['proofs 'result]}
   'c11-build-safety-proof-table
   {:arity 2 :params ['nodes 'result]}
   'c11-build-mir-pass-contract
   {:arity 0 :params []}
   'c11-nodes-before-id
   {:arity 3 :params ['nodes 'node-id 'result]}
   'c11-nodes-from-id
   {:arity 2 :params ['nodes 'node-id]}
   'c11-build-source-map
   {:arity 2 :params ['nodes 'result]}})

(def p15-s23-c11-mir-max-carrier-nodes 16384)
(def p15-s23-c11-mir-max-final-artifact-carrier-nodes 32768)
(def p15-s23-c11-mir-max-carrier-depth 256)

(def p15-s23-c11-mir-allowed-opcodes uniform.mir/allowed-opcodes)

(def p15-s23-c11-mir-allowed-source-operations uniform.mir/allowed-source-operations)

(def ^:private ^clojure.lang.Var mir-pr-var #'clojure.core/pr)
(def ^:private original-mir-pr-root (.getRawRoot mir-pr-var))

(defn- p15-s23-fast-write-string!
  [^java.io.Writer writer ^String s]
  (.write writer "\"")
  (let [n (.length s)]
    (loop [i 0 start 0]
      (if (= i n)
        (when (< start i) (.write writer s (int start) (int (- i start))))
        (let [escaped (case (.charAt s i)
                        \newline "\\n"
                        \tab "\\t"
                        \return "\\r"
                        \" "\\\""
                        \\ "\\\\"
                        \formfeed "\\f"
                        \backspace "\\b"
                        nil)]
          (if escaped
            (do
              (when (< start i) (.write writer s (int start) (int (- i start))))
              (.write writer ^String escaped)
              (recur (inc i) (inc i)))
            (recur (inc i) start))))))
  (.write writer "\""))

(defn- p15-s23-write-fast-scalar!
  [^java.io.Writer writer value fast-scalar?]
  (if-not fast-scalar?
    (pr value)
    (let [c (class value)]
      (cond
        (nil? value) (.write writer "nil")
        (identical? clojure.lang.Keyword c) (.write writer (.toString ^clojure.lang.Keyword value))
        (identical? String c) (p15-s23-fast-write-string! writer ^String value)
        (identical? Boolean c) (.write writer (if value "true" "false"))
        (or (identical? Long c) (identical? Integer c) (identical? Short c) (identical? Byte c))
        (.write writer (.toString ^Object value))
        (and (identical? clojure.lang.Symbol c)
             (nil? (.meta ^clojure.lang.IObj value)))
        (.write writer (.toString ^clojure.lang.Symbol value))
        :else (pr value)))))

(defn- p15-s23-fast-write-string-sb!
  [^StringBuilder sb ^String s]
  (.append sb \")
  (let [n (.length s)]
    (loop [i 0 start 0]
      (if (= i n)
        (when (< start i) (.append sb ^CharSequence s (int start) (int i)))
        (let [escaped (case (.charAt s i)
                        \newline "\\n"
                        \tab "\\t"
                        \return "\\r"
                        \" "\\\""
                        \\ "\\\\"
                        \formfeed "\\f"
                        \backspace "\\b"
                        nil)]
          (if escaped
            (do
              (when (< start i) (.append sb ^CharSequence s (int start) (int i)))
              (.append sb ^String escaped)
              (recur (inc i) (inc i)))
            (recur (inc i) start))))))
  (.append sb \"))

(defn- p15-s23-fast-canonical-key
  ^String [ck]
  (let [c (class ck)]
    (cond
      (nil? ck) "nil"
      (identical? clojure.lang.Keyword c) (.toString ^clojure.lang.Keyword ck)
      (identical? String c) (let [sb (StringBuilder. (+ (.length ^String ck) 2))]
                              (p15-s23-fast-write-string-sb! sb ^String ck)
                              (.toString sb))
      (identical? Boolean c) (if ck "true" "false")
      (or (identical? Long c) (identical? Integer c) (identical? Short c) (identical? Byte c))
      (.toString ^Object ck)
      (and (identical? clojure.lang.Symbol c)
           (nil? (.meta ^clojure.lang.IObj ck)))
      (.toString ^clojure.lang.Symbol ck)
      :else (pr-str ck))))

(def ^:private ^java.util.Comparator p15-s23-mir-entry-comparator
  (reify java.util.Comparator
    (compare [_ a b]
      (.compareTo ^String (aget ^objects a 0) ^String (aget ^objects b 0)))))

(defn- p15-s23-canonical-map-key
  [k]
  (let [c (class k)]
    (if (or (nil? k)
            (identical? clojure.lang.Keyword c)
            (identical? String c)
            (identical? Boolean c)
            (identical? Long c)
            (identical? Integer c)
            (identical? Short c)
            (identical? Byte c)
            (identical? clojure.lang.Symbol c))
      k
      (c-backend-canonical-value k))))

(defn- p15-s23-write-small-keyword-map!
  [value ^java.io.Writer writer fast-scalar? n write-preimage!]
  (let [n (int n)
        ks (make-array String n)
        vs (object-array n)
        ^java.util.Iterator it (.iterator ^Iterable value)]
    (if (loop [i 0]
          (if (.hasNext it)
            (let [^java.util.Map$Entry e (.next it)
                  k (.getKey e)]
              (if (and (identical? clojure.lang.Keyword (class k))
                       (nil? (.getNamespace ^clojure.lang.Keyword k)))
                (let [kstr (.toString ^clojure.lang.Keyword k)
                      v (.getValue e)]
                  (loop [j i]
                    (if (and (> j 0)
                             (pos? (.compareTo ^String (aget ^"[Ljava.lang.String;" ks (dec j)) kstr)))
                      (do
                        (aset ^"[Ljava.lang.String;" ks j (aget ^"[Ljava.lang.String;" ks (dec j)))
                        (aset vs j (aget vs (dec j)))
                        (recur (dec j)))
                      (do
                        (aset ^"[Ljava.lang.String;" ks j kstr)
                        (aset vs j v))))
                  (recur (inc i)))
                false))
            true))
      (do
        (.write writer "{")
        (loop [i 0]
          (when (< i n)
            (when (pos? i) (.write writer ", "))
            (.write writer ^String (aget ^"[Ljava.lang.String;" ks i))
            (.write writer " ")
            (write-preimage! (aget vs i) writer fast-scalar?)
            (recur (inc i))))
        (.write writer "}")
        true)
      false)))

(defn- p15-s23-write-canonical-mir-preimage!
  [value ^java.io.Writer writer fast-scalar?]
  (cond
    (map? value)
    (if (and fast-scalar? (not *print-meta*))
      (let [n (count value)]
        (cond
          (zero? n)
          (.write writer "{}")

          (= n 1)
          (let [^java.util.Map$Entry e (.next (.iterator ^Iterable value))
                ck (p15-s23-canonical-map-key (.getKey e))
                v (.getValue e)
                lifted-namespace (when (and *print-namespace-maps* (qualified-ident? ck))
                                   (namespace ck))]
            (when lifted-namespace
              (.write writer "#:")
              (.write writer ^String lifted-namespace))
            (.write writer "{")
            (if lifted-namespace
              (let [unqualified (if (symbol? ck) (symbol nil (name ck)) (keyword nil (name ck)))]
                (p15-s23-write-fast-scalar! writer unqualified true))
              (p15-s23-write-fast-scalar! writer ck true))
            (.write writer " ")
            (p15-s23-write-canonical-mir-preimage! v writer fast-scalar?)
            (.write writer "}"))

          (and (<= n 16)
               (p15-s23-write-small-keyword-map! value writer fast-scalar? n
                                                 p15-s23-write-canonical-mir-preimage!))
          nil

          :else
          (let [arr (object-array n)
                ^java.util.Iterator it (.iterator ^Iterable value)]
            (loop [i 0]
              (when (.hasNext it)
                (let [^java.util.Map$Entry e (.next it)
                      ck (p15-s23-canonical-map-key (.getKey e))
                      ks (p15-s23-fast-canonical-key ck)
                      entry (object-array 3)]
                  (aset entry 0 ks)
                  (aset entry 1 ck)
                  (aset entry 2 (.getValue e))
                  (aset arr i entry)
                  (recur (inc i)))))
            (java.util.Arrays/sort arr p15-s23-mir-entry-comparator)
            (let [m (loop [i 1 write-idx 0]
                      (if (= i n)
                        (inc write-idx)
                        (let [^objects prev (aget arr write-idx)
                              ^objects curr (aget arr i)]
                          (if (.equals ^String (aget prev 0) ^String (aget curr 0))
                            (do (aset prev 2 (aget curr 2))
                                (recur (inc i) write-idx))
                            (let [next-idx (inc write-idx)]
                              (when (not= next-idx i)
                                (aset arr next-idx curr))
                              (recur (inc i) next-idx))))))
                  first-ck (aget ^objects (aget arr 0) 1)
                  lifted-namespace
                  (when (and *print-namespace-maps* (qualified-ident? first-ck))
                    (let [candidate (namespace first-ck)]
                      (when (loop [i 1]
                              (if (= i m)
                                true
                                (let [ck (aget ^objects (aget arr i) 1)]
                                  (if (and (qualified-ident? ck) (= candidate (namespace ck)))
                                    (recur (inc i))
                                    false))))
                        candidate)))]
              (when lifted-namespace
                (.write writer "#:")
                (.write writer ^String lifted-namespace))
              (.write writer "{")
              (loop [i 0]
                (let [^objects entry (aget arr i)
                      ^String ks (aget entry 0)
                      ck (aget entry 1)
                      item (aget entry 2)]
                  (if lifted-namespace
                    (let [unqualified (if (symbol? ck) (symbol nil (name ck)) (keyword nil (name ck)))]
                      (p15-s23-write-fast-scalar! writer unqualified true))
                    (.write writer ks))
                  (.write writer " ")
                  (p15-s23-write-canonical-mir-preimage! item writer fast-scalar?)
                  (let [next-i (inc i)]
                    (when (< next-i m)
                      (.write writer ", ")
                      (recur next-i)))))
              (.write writer "}")))))
      (let [ordered (into (sorted-map-by c-backend-canonical-key-compare)
                          (map (fn [[key item]] [(c-backend-canonical-value key) item]))
                          value)
            entries (seq ordered)
            first-key (ffirst entries)
            lifted-namespace
            (when (and *print-namespace-maps* (qualified-ident? first-key))
              (let [candidate (namespace first-key)]
                (when (every? (fn [[key]]
                                (and (qualified-ident? key) (= candidate (namespace key))))
                              entries)
                  candidate)))]
        (when lifted-namespace
          (.write writer "#:")
          (.write writer ^String lifted-namespace))
        (.write writer "{")
        (when entries
          (loop [[[key item] & remaining] entries]
            (if lifted-namespace
              (let [unqualified (if (symbol? key) (symbol nil (name key)) (keyword nil (name key)))]
                (p15-s23-write-fast-scalar! writer unqualified fast-scalar?))
              (p15-s23-write-fast-scalar! writer key fast-scalar?))
            (.write writer " ")
            (p15-s23-write-canonical-mir-preimage! item writer fast-scalar?)
            (when remaining
              (.write writer ", ")
              (recur remaining))))
        (.write writer "}")))

    (vector? value)
    (let [n (count value)]
      (.write writer "[")
      (when (pos? n)
        (loop [i 0]
          (p15-s23-write-canonical-mir-preimage! (nth value i) writer fast-scalar?)
          (let [next-i (inc i)]
            (when (< next-i n)
              (.write writer " ")
              (recur next-i)))))
      (.write writer "]"))

    (seq? value)
    (do
      (.write writer "[")
      (when-let [items (seq value)]
        (loop [[item & remaining] items]
          (p15-s23-write-canonical-mir-preimage! item writer fast-scalar?)
          (when remaining
            (.write writer " ")
            (recur remaining))))
      (.write writer "]"))

    :else
    (if (and fast-scalar?
             (let [c (class value)]
               (or (nil? value)
                   (identical? clojure.lang.Keyword c)
                   (identical? String c)
                   (identical? Boolean c)
                   (identical? Long c)
                   (identical? Integer c)
                   (identical? Short c)
                   (identical? Byte c)
                   (identical? clojure.lang.Symbol c))))
      (p15-s23-write-fast-scalar! writer value true)
      (p15-s23-write-fast-scalar! writer (c-backend-canonical-value value) fast-scalar?))))

(defn p15-s23-c11-mir-digest
  [value]
  (let [fast-scalar? (and (identical? (.getRawRoot mir-pr-var) original-mir-pr-root)
                          (nil? (.getThreadBinding mir-pr-var))
                          *print-readably*)]
    (str "sha256:"
         (digest/sha256-output-hex
          (fn [output]
            (with-open [writer (java.io.BufferedWriter.
                                (java.io.OutputStreamWriter.
                                 output java.nio.charset.StandardCharsets/UTF_8)
                                65536)]
              (binding [*out* writer]
                ;; The usual printer uses these delimiters with unrestricted depth
                ;; and width. Delegate the alternate formats to the original printer.
                (if (or *print-dup* *print-level* *print-length*)
                  (pr (c-backend-canonical-value value))
                  (p15-s23-write-canonical-mir-preimage! value writer fast-scalar?)))))))))

(defn p15-s23-c11-mir-safe-source-path
  [source-path]
  (if (and (string? source-path)
           (<= (.length ^String source-path) 4096)
           (try
             (= :valid
                (:status
                 (p15-s23-closed-core-diagnostic-utf8-count
                  source-path 4096)))
             (catch InterruptedException interrupted
               (.interrupt (Thread/currentThread))
               (throw interrupted))
             (catch Exception _ false)))
    source-path
    "<c11-mir>"))

(def p15-s23-c11-mir-diagnostic-fact-keys
  #{:missing-fact :conditional-count :requested-target :source-target
    :module-id :function-id :block-id :operation-id :op-id :value-id
    :source-operation :checked-core-artifact-id :mir-id :syntax-id :origin-id
    :core-node-id :c2-form-id :lowering-rule :expected-type :actual-type
    :expected :actual
    :effect :capability :provider :grant :owner-id :borrow-id :region-id
    :resource-id :control-path :specialized-safe-rule :safety-mode
    :proof-id :runtime-check :unsafe-audit :boundary-identity-reason
    :expected-source-bytes :observed-source-bytes
    :expected-source-content-hash :observed-source-content-hash
    :observed-plan-semantic-hash :observed-functions-semantic-hash
    :observed-builder-semantic-hash :construction-mode
    :checked-core-artifact-kind :checked-core-context-kind
    :checked-core-ingress-mode :checked-core-semantic-authority
    :checked-core-verification-status :checked-core-ingress-schema-version
    :producer-diagnostic-id
    :observed-nodes :observed-depth
    :observed-width :maximum-width :observed-total-scalar-bytes
    :maximum-total-scalar-bytes :maximum-nodes :maximum-depth
    :runtime-contract-definition :bounded-reason})
