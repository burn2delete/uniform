(declare ^:private p15-s23-stage2-native-carrier-header)
(declare ^:private p15-s23-stage2-hosted-native-data)
(declare ^:private p15-s23-hosted-native-view-reason)

(declare ^:private p15-s23-host-carrier-header)
(declare p15-s23-trusted-carrier-validation)

(defn- p15-s23-stage2-native-nonempty?
  [plan value]
  (let [[kind _ extent text-length] (p15-s23-stage2-native-carrier-header plan value)]
    (case kind
      (:vector :map :tree-map :set) (pos? extent)
      :subvector (and (nil? (p15-s23-hosted-native-view-reason value (java.util.IdentityHashMap.)))
                      (pos? extent))
      :string (pos? text-length)
      :list-node true
      false)))

(defn- p15-s23-stage2-native-list-extent
  [plan values]
  (let [seen (java.util.IdentityHashMap.)]
    (loop [tail values prefix-size 0]
      (let [[kind _ extent _ _ link] (p15-s23-stage2-native-carrier-header plan tail)]
        (cond
          (contains? #{:nil :empty-list} kind) prefix-size
          (and (= :list-node kind) (integer? extent) (pos? extent)) (+' prefix-size extent)
          (and (= :list-node kind) (nil? extent))
          (do
            (when (.put seen tail true)
              (throw (IllegalArgumentException. "native-collection-count requires a finite native List")))
            (recur link (inc' prefix-size)))
          :else
          (throw (IllegalArgumentException. "native-collection-count requires an intact native List")))))))

(defn- p15-s23-stage2-native-collection-count
  [plan value]
  (let [[kind _ extent] (p15-s23-stage2-native-carrier-header plan value)]
    (cond
      (and (integer? extent) (not (neg? extent))
           (or (contains? #{:vector :map :tree-map :set :empty-list :list-node} kind)
               (and (= :subvector kind)
                    (nil? (p15-s23-hosted-native-view-reason value (java.util.IdentityHashMap.))))))
      extent
      (and (= :list-node kind) (nil? extent))
      (p15-s23-stage2-native-list-extent plan value)
      (and (= :unsupported kind) (= :tree-set (first (p15-s23-host-carrier-header value))))
      (.count ^clojure.lang.PersistentTreeSet value)
      :else
      (throw (IllegalArgumentException. "native-collection-count requires a native persistent collection")))))

(defn- p15-s23-stage2-integer-sign?
  [plan value strictly-positive?]
  (let [kind (first (p15-s23-stage2-native-carrier-header plan value))]
    (and (contains? #{:integer8 :integer16 :integer32 :integer64 :big-int :big-integer} kind)
         (if strictly-positive? (pos? value) (not (neg? value))))))

(defn- p15-s23-stage2-unsigned-byte-in-range?
  [plan value lower upper]
  (and (p15-s23-stage2-integer-sign? plan value false)
       (<= lower value upper)))

(defn- logical-segment?
  [^String text start end]
  (let [length (- end start)]
    (and (pos? length)
         (case length
           1 (not= \. (.charAt text start))
           2 (not (and (= \. (.charAt text start)) (= \. (.charAt text (inc start)))))
           true))))

(defn- p15-s23-stage2-logical-path?
  [plan value reference?]
  (and (= :string (first (p15-s23-stage2-native-carrier-header plan value)))
       (let [^String text value
             length (.length text)
             drive-absolute? (and reference? (<= 3 length)
                                  (= \: (.charAt text 1))
                                  (= \/ (.charAt text 2)))]
         (and (not drive-absolute?)
              (loop [index 0 start 0]
                (if (= index length)
                  (logical-segment? text start index)
                  (let [character (.charAt text index)]
                    (cond
                      (= character \\) false
                      (and (not reference?) (= character \:)) false
                      (= character \/) (if (logical-segment? text start index)
                                         (recur (inc index) (inc index))
                                         false)
                      :else (recur (inc index) start)))))))))

(defn- p15-s23-stage2-native-reference-id?
  [plan value]
  (let [kind (first (p15-s23-stage2-native-carrier-header plan value))]
    (if (= :string kind)
      (p15-s23-stage2-logical-path? plan value true)
      (contains? #{:keyword :symbol :integer8 :integer16 :integer32 :integer64 :big-int :big-integer} kind))))

(defn- p15-s23-stage2-scalar-id?
  [plan value]
  (let [[kind metadata?] (p15-s23-stage2-native-carrier-header plan value)]
    (and (not metadata?)
         (contains? #{:nil :boolean :character :string :symbol :keyword
                      :integer8 :integer16 :integer32 :integer64 :big-int :big-integer} kind))))

(defn- p15-s23-stage2-native-vector?
  [plan values]
  ;; Inspect the physical carrier and its backing links before traversing it.
  (let [kind (first (p15-s23-stage2-native-carrier-header plan values))]
    (or (= :vector kind)
        (and (= :subvector kind)
             (nil? (p15-s23-hosted-native-view-reason values (java.util.IdentityHashMap.)))))))

(defn- p15-s23-stage2-native-vector-index
  [plan operation values index]
  (when-not (and (p15-s23-stage2-native-vector? plan values)
                 (p15-s23-stage2-integer-sign? plan index false)
                 (< index (count values)))
    (throw (IllegalArgumentException.
            (str operation " requires a native Vector and an in-bounds Integer index"))))
  (int index))

(defn- p15-s23-stage2-native-vector-nth
  [plan values index]
  (nth values (p15-s23-stage2-native-vector-index plan 'nth values index)))

(defn- p15-s23-stage2-native-vector-replace
  [plan entry]
  (when-not (and (p15-s23-stage2-native-vector? plan entry) (= 3 (count entry)))
    (throw (IllegalArgumentException. "native-vector-replace requires a native [Vector index value] entry")))
  (let [[values index replacement] entry
        position (p15-s23-stage2-native-vector-index plan 'native-vector-replace values index)]
    (assoc values position replacement)))

(def ^:private p15-s23-native-value-kinds
  {Byte :integer Short :integer Integer :integer Long :integer
   clojure.lang.BigInt :integer java.math.BigInteger :integer
   clojure.lang.Ratio :ratio java.math.BigDecimal :decimal Float :float32 Double :float64
   String :string Boolean :boolean Character :character clojure.lang.Symbol :symbol clojure.lang.Keyword :keyword
   clojure.lang.PersistentArrayMap :map clojure.lang.PersistentHashMap :map clojure.lang.PersistentTreeMap :map
   clojure.lang.PersistentHashSet :set clojure.lang.PersistentTreeSet :set
   clojure.lang.PersistentList :list clojure.lang.PersistentList$EmptyList :list clojure.lang.Cons :list})

(defn- p15-s23-stage2-native-value-kind
  [plan value]
  (p15-s23-stage2-native-carrier-header plan nil)
  (let [kind (first (p15-s23-host-carrier-header value))]
    (cond
      (= :unsupported kind) :unsupported
      (= :nil kind) :nil
      (and (contains? #{clojure.lang.PersistentVector clojure.lang.APersistentVector$SubVector} (class value)) (p15-s23-stage2-native-vector? plan value)) :vector
      :else (get p15-s23-native-value-kinds (class value) :unsupported))))

(defn- p15-s23-stage2-native-traversal-items
  [plan value]
  (case (p15-s23-stage2-native-value-kind plan value)
    :vector value
    :set (into [] value)
    :list
    (let [seen (java.util.IdentityHashMap.)]
      (loop [items value result (transient [])]
        (let [[kind _ _ _ head tail] (p15-s23-stage2-native-carrier-header plan items)]
          (case kind
            (:nil :empty-list) (persistent! result)
            :list-node
            (do
              (when (.put seen items true)
                (throw (IllegalArgumentException. "native-traversal-items requires a finite native List")))
              (recur tail (conj! result head)))
            (throw (IllegalArgumentException. "native-traversal-items requires an intact native List"))))))
    (:map :unsupported)
    (throw (IllegalArgumentException. "native-traversal-items requires a native non-Map datum"))
    []))

(defn- p15-s23-stage2-native-list-to-set
  [plan values]
  (let [[kind] (p15-s23-stage2-native-carrier-header plan values)]
    (when-not (contains? #{:empty-list :list-node} kind)
      (throw (IllegalArgumentException. "native-list-to-set requires a native List")))
    (when-not (= :passed (:status (p15-s23-trusted-carrier-validation values :default-only)))
      (throw (IllegalArgumentException. "native-list-to-set requires checked native data members")))
    (into #{} values)))

(defn- p15-s23-stage2-native-entry-list-to-map
  [plan entries operation key-valid? key-description]
  (let [[kind] (p15-s23-stage2-native-carrier-header plan entries)]
    (when-not (contains? #{:empty-list :list-node} kind)
      (throw (IllegalArgumentException. (str operation " requires a native List"))))
    (let [items (p15-s23-stage2-native-traversal-items plan entries)]
      (doseq [entry items]
        (when-not (and (p15-s23-stage2-native-vector? plan entry)
                       (= 2 (count entry))
                       (key-valid? (nth entry 0)))
          (throw (IllegalArgumentException.
                  (str operation " requires native [" key-description " value] entries")))))
      (into {} items))))

(defn- p15-s23-stage2-native-data-map-insert-missing
  [plan entry]
  (when-not (and (p15-s23-stage2-native-vector? plan entry) (= 3 (count entry)))
    (throw (IllegalArgumentException. "native-data-map-insert-missing requires a native [Map key value] entry")))
  (let [[index key value] entry
        checked-key? #(= :passed (:status (p15-s23-trusted-carrier-validation % :default-only)))]
    (when-not (and (= :map (first (p15-s23-stage2-native-carrier-header plan index)))
                   (checked-key? key)
                   (every? checked-key? (keys index)))
      (throw (IllegalArgumentException.
              "native-data-map-insert-missing requires a native hash or array Map with checked data keys")))
    (if-let [existing (find index key)]
      [true (val existing) index]
      [false nil (assoc index key value)])))

(defn- p15-s23-stage2-native-first-datum
  [plan values]
  (let [[kind _ extent _ list-head] (p15-s23-stage2-native-carrier-header plan values)]
    (cond
      (= :list-node kind) list-head
      (and (p15-s23-stage2-native-vector? plan values) (pos? extent)) (nth values 0)
      :else (throw (IllegalArgumentException. "expected a nonempty native List or Vector")))))

(defn- p15-s23-stage2-native-first-map
  [plan values]
  (let [head (p15-s23-stage2-native-first-datum plan values)]
    (when-not (contains? #{:map :tree-map} (first (p15-s23-stage2-native-carrier-header plan head)))
      (throw (IllegalArgumentException. "native-first-map requires a native Map head")))
    head))

(defn- p15-s23-stage2-native-rest-list
  [plan values]
  (let [[kind _ extent _ _ tail] (p15-s23-stage2-native-carrier-header plan values)]
    (cond
      (= :empty-list kind) '()
      (and (= :list-node kind) (integer? extent) (pos? extent))
      (if (= 1 extent)
        '()
        (let [[tail-kind _ tail-extent] (p15-s23-stage2-native-carrier-header plan tail)]
          (when-not (and (= :list-node tail-kind) (= (dec extent) tail-extent))
            (throw (IllegalArgumentException. "native-rest-list requires an intact native List tail")))
          tail))
      (p15-s23-stage2-native-vector? plan values)
      (p15-s23-seed-readable-normalized-rest values)
      :else
      (throw (IllegalArgumentException. "native-rest-list requires a native List or Vector")))))

(defn- p15-s23-stage2-native-list-prepend-vector
  [plan suffix items]
  (let [[kind _ extent] (p15-s23-stage2-native-carrier-header plan suffix)]
    (when-not (and (or (= :empty-list kind)
                      (and (= :list-node kind) (integer? extent) (pos? extent)))
                   (p15-s23-stage2-native-vector? plan items))
      (throw (IllegalArgumentException. "native-list-prepend-vector requires a native List and Vector")))
    (loop [index (dec (count items)) result suffix]
      (if (neg? index) result
        (recur (dec index) (conj result (nth items index)))))))

(defn- p15-s23-stage2-scalar-id-vector?
  [plan values]
  (and (p15-s23-stage2-native-vector? plan values)
       (every? #(p15-s23-stage2-scalar-id? plan %) values)))

(defn- p15-s23-stage2-sha256-id?
  [plan value]
  (and (= :string (first (p15-s23-stage2-native-carrier-header plan value)))
       (some? (re-matches #"sha256:[0-9a-f]{64}" value))))

(defn- p15-s23-stage2-scalar-id-member?
  [plan values needle]
  (when-not (and (p15-s23-stage2-scalar-id? plan needle)
                 (p15-s23-stage2-scalar-id-vector? plan values))
    (throw (IllegalArgumentException. "scalar-id-member? requires a native Vector and scalar IDs")))
  (boolean (some #(= needle %) values)))

(defn- p15-s23-stage2-scalar-ids-unique?
  [plan values observed]
  (when-not (and (p15-s23-stage2-scalar-id-vector? plan values)
                 (p15-s23-stage2-scalar-id-vector? plan observed))
    (throw (IllegalArgumentException. "scalar-ids-unique? requires two native Vectors of scalar IDs")))
  (loop [remaining (seq values) seen (set observed)]
    (if remaining
      (let [value (first remaining)]
        (if (contains? seen value)
          false
          (recur (next remaining) (conj seen value))))
      true)))

(defn- p15-s23-stage2-exact-keyword-keys?
  [plan value expected]
  (let [header #(p15-s23-stage2-native-carrier-header plan %)
        [map-kind _ map-count] (header value)
        [set-kind _ set-count] (header expected)
        keyword-id? #(= :keyword (first (header %)))]
    (and (contains? #{:map :tree-map} map-kind)
         (= :set set-kind)
         (= map-count set-count)
         (every? keyword-id? expected)
         (let [stored-keys (keys value)]
           (and (every? keyword-id? stored-keys)
                (every? #(contains? expected %) stored-keys))))))

(defn- p15-s23-stage2-singleton-ordinal-map?
  [plan value expected-key]
  (let [header #(p15-s23-stage2-native-carrier-header plan %)
        [kind _ extent] (header value)]
    (and (contains? #{:map :tree-map} kind)
         (= 1 extent)
         (= :keyword (first (header expected-key)))
         (let [entry (first value)
               actual-key (key entry)]
           (and (= :keyword (first (header actual-key)))
                (= expected-key actual-key)
                (p15-s23-stage2-integer-sign? plan (val entry) false))))))

(defn- p15-s23-stage2-native-map-entry-list
  [plan value]
  (when-not (contains? #{:map :tree-map} (first (p15-s23-stage2-native-carrier-header plan value)))
    (throw (IllegalArgumentException. "native-map-entry-list requires a native persistent Map")))
  ;; Use stored iteration order without performing key lookup or comparison.
  (apply list (map (fn [entry] [(key entry) (val entry)]) value)))

(defn- p15-s23-stage2-native-map-keyword-entry
  [plan operation value expected]
  (let [value-kind (first (p15-s23-stage2-native-carrier-header plan value))
        expected-kind (first (p15-s23-stage2-native-carrier-header plan expected))]
    (when-not (and (or (identical? :map value-kind) (identical? :tree-map value-kind))
                   (identical? :keyword expected-kind))
      (throw (IllegalArgumentException. (str operation " requires a native Map and Keyword"))))
    ;; Walk stored entries so no foreign comparator or key callback can run.
    (some (fn [entry]
            (let [stored (key entry)]
              (when (and (identical? clojure.lang.Keyword (class stored))
                         (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored)))
                         (= expected stored))
                entry)))
          value)))

(defn- p15-s23-stage2-native-map-ordinal
  [plan value expected]
  (let [entry (p15-s23-stage2-native-map-keyword-entry plan 'native-map-ordinal value expected)
        ordinal (when entry (val entry))]
    (when-not (p15-s23-stage2-integer-sign? plan ordinal false)
      (throw (IllegalArgumentException. "native-map-ordinal requires a stored native nonnegative Integer")))
    ordinal))

(defn- p15-s23-stage2-native-scalar-map-values
  [plan value query-keys]
  (when-not (and (= :map (first (p15-s23-stage2-native-carrier-header plan value)))
                 (p15-s23-stage2-native-vector? plan query-keys))
    (throw (IllegalArgumentException. "native-scalar-map-values requires a native hash or array Map and Vector")))
  (when-not (and (every? #(p15-s23-stage2-scalar-id? plan %) (keys value))
                 (every? #(p15-s23-stage2-scalar-id? plan %) query-keys))
    (throw (IllegalArgumentException. "native-scalar-map-values requires native scalar keys")))
  (mapv #(get value %) query-keys))

(defn- p15-s23-stage2-bootstrap-native-identical?
  [plan left right]
  (let [module (:module plan)]
    (when-not (and (true? (:compiler-artifact-plan? plan))
                   (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                   (= :meta (:profile module))
                   (= :jvm (:target module)))
      (throw (IllegalArgumentException.
              "bootstrap-native-identical? requires a compiler-artifact meta/JVM plan"))))
  (identical? left right))

(defn- p15-s23-stage2-bootstrap-symbol-utf16-unit-count
  [plan value]
  (let [module (:module plan)]
    (when-not (and (true? (:compiler-artifact-plan? plan))
                   (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                   (= :meta (:profile module))
                   (= :jvm (:target module)))
      (throw (IllegalArgumentException.
              "bootstrap-symbol-utf16-unit-count requires a compiler-artifact meta/JVM plan"))))
  (when-not (identical? clojure.lang.Symbol (class value))
    (throw (IllegalArgumentException.
            "bootstrap-symbol-utf16-unit-count requires a native Symbol")))
  (let [^clojure.lang.Symbol value value
        ^String name (.getName value)
        ^String namespace (.getNamespace value)]
    ;; Native null names render as nil unqualified, or four literal units when
    ;; qualified. Long arithmetic keeps two maximal String lengths representable.
    (+ (if (nil? name) (if (nil? namespace) 0 4) (long (.length name)))
       (if (nil? namespace) 0 (inc (long (.length namespace)))))))

(def ^:private p15-s23-runtime-builtin-operations
  {:add #'p15-s23-stage2-runtime-add
   :subtract #'p15-s23-stage2-runtime-subtract
   :multiply #'p15-s23-stage2-runtime-multiply
   :divide #'p15-s23-stage2-runtime-divide
   :equal #'p15-s23-stage2-runtime-equal
   :less-than #'p15-s23-stage2-runtime-less-than
   :greater-than #'p15-s23-stage2-runtime-greater-than
   :less-than-or-equal #'p15-s23-stage2-runtime-less-than-or-equal
   :greater-than-or-equal #'p15-s23-stage2-runtime-greater-than-or-equal
   :str #'p15-s23-stage2-runtime-str
   :assert-min-arity! #'p15-s23-stage2-runtime-assert-min-arity!
   :assert-exact-arity! #'p15-s23-stage2-runtime-assert-exact-arity!
   :assert-even-arity! #'p15-s23-stage2-runtime-assert-even-arity!
   :assert-between-arity! #'p15-s23-stage2-runtime-assert-between-arity!
   :fail-call-arity! #'p15-s23-stage2-runtime-fail-call-arity!
   :readable-pr-str #'p15-s23-seed-readable-pr-str
   :normalized-rest #'p15-s23-seed-readable-normalized-rest})

(defn p15-s23-stage2-runtime-invoke-builtin
  ([plan callee args]
   (p15-s23-stage2-runtime-invoke-builtin nil plan callee args))
  ([runtime plan callee args]
   (p15-s23-stage2-runtime-invoke-builtin runtime plan callee args nil nil))
  ([runtime plan callee args instruction public-invocation-scope]
  (try
    (case callee
      build-read-declared-input
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (declared-reader-bridge/read! runtime plan instruction args public-invocation-scope))
      scalar-id-member?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-scalar-id-member? plan (nth args 0) (nth args 1)))
      scalar-ids-unique?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-scalar-ids-unique? plan (nth args 0) (nth args 1)))
      sha256-id?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-sha256-id? plan (nth args 0)))
      keyword-vector?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (let [values (nth args 0)]
            (and (p15-s23-stage2-native-vector? plan values)
                 (every? #(= :keyword (first (p15-s23-stage2-native-carrier-header plan %))) values))))
      sha256-id-vector?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (let [values (nth args 0)]
            (and (p15-s23-stage2-native-vector? plan values)
                 (every? #(p15-s23-stage2-sha256-id? plan %) values))))
      native-reference-id?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-reference-id? plan (nth args 0)))
      reference-id-vector?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (let [values (nth args 0)]
            (and (p15-s23-stage2-native-vector? plan values)
                 (every? #(p15-s23-stage2-native-reference-id? plan %) values))))
      unsigned-byte-vector?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (let [values (nth args 0)]
            (and (p15-s23-stage2-native-vector? plan values)
                 (every? #(p15-s23-stage2-unsigned-byte-in-range? plan % 0 255) values))))
      logical-source-path?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-logical-path? plan (nth args 0) false))
      logical-reference-id?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-logical-path? plan (nth args 0) true))
      nonnegative-integer?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-integer-sign? plan (nth args 0) false))
      positive-integer?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-integer-sign? plan (nth args 0) true))
      utf8-continuation-byte?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-unsigned-byte-in-range? plan (nth args 0) 128 191))
      (exact-integer-add exact-integer-subtract exact-integer-multiply nonnegative-integer-quotient)
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (when-not (every? #(= :integer (p15-s23-stage2-native-value-kind plan %)) args)
            (throw (IllegalArgumentException. (str callee " requires two native exact Integers"))))
          (let [left (nth args 0) right (nth args 1)]
            (case callee
              exact-integer-add (+' left right)
              exact-integer-subtract (-' left right)
              exact-integer-multiply (*' left right)
              nonnegative-integer-quotient
              (if (and (not (neg? left)) (pos? right))
                (quot left right)
                (throw (IllegalArgumentException.
                        "nonnegative-integer-quotient requires a nonnegative dividend and a positive divisor"))))))
      native-map-entry-list
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-map-entry-list plan (nth args 0)))
      native-map-ordinal
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-map-ordinal plan (nth args 0) (nth args 1)))
      native-map-datum
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (some-> (p15-s23-stage2-native-map-keyword-entry plan callee (nth args 0) (nth args 1)) val))
      native-scalar-map-values
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-scalar-map-values plan (nth args 0) (nth args 1)))
      native-data-equal?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-carrier-header plan nil)
          (when-not (every? #(= :passed (:status (p15-s23-trusted-carrier-validation % :default-only))) args)
            (throw (IllegalArgumentException. "native-data-equal? requires two checked native data values")))
          (p15-s23-stage2-runtime-equal args))
      native-data-matches?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-carrier-header plan nil)
          (and (every? #(= :passed (:status (p15-s23-trusted-carrier-validation % :default-only :replay-value))) args)
               (p15-s23-stage2-runtime-equal args)))
      native-list-prepend-vector
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-list-prepend-vector plan (nth args 0) (nth args 1)))
      (nth native-vector-datum)
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-vector-nth plan (nth args 0) (nth args 1)))
      native-vector-ordinal
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (let [ordinal (p15-s23-stage2-native-vector-nth plan (nth args 0) (nth args 1))]
            (when-not (p15-s23-stage2-integer-sign? plan ordinal false)
              (throw (IllegalArgumentException. "native-vector-ordinal requires a stored native nonnegative Integer")))
            ordinal))
      native-rest-list
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-rest-list plan (nth args 0)))
      native-value-kind
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-value-kind plan (nth args 0)))
      native-traversal-items
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-traversal-items plan (nth args 0)))
      native-list-to-set
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-list-to-set plan (nth args 0)))
      native-entry-list-to-map
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-entry-list-to-map
           plan (nth args 0) callee #(p15-s23-stage2-scalar-id? plan %) "scalar-key"))
      native-data-entry-list-to-map
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-entry-list-to-map
           plan (nth args 0) callee
           #(= :passed (:status (p15-s23-trusted-carrier-validation % :default-only)))
           "checked-data-key"))
      native-vector-replace
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-vector-replace plan (nth args 0)))
      native-data-map-insert-missing
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-data-map-insert-missing plan (nth args 0)))
      native-datum-list
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-carrier-header plan nil)
          (list (nth args 0)))
      native-first-datum
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-first-datum plan (nth args 0)))
      native-first-map
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-first-map plan (nth args 0)))
      native-collection-count
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-collection-count plan (nth args 0)))
      native-string-code-unit-count
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (let [[kind _ _ units] (p15-s23-stage2-native-carrier-header plan (nth args 0))]
            (if (= :string kind)
              units
              (throw (IllegalArgumentException. "native-string-code-unit-count requires a native String")))))
      native-nonempty?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-nonempty? plan (nth args 0)))
      singleton-ordinal-map?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-singleton-ordinal-map? plan (nth args 0) (nth args 1)))
      exact-keyword-keys?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-exact-keyword-keys? plan (nth args 0) (nth args 1)))
      hosted-native-data-preflight
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-hosted-native-data plan (nth args 0)))
      bootstrap-native-identical?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-bootstrap-native-identical? plan (nth args 0) (nth args 1)))
      bootstrap-native-carrier-header
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-carrier-header plan (nth args 0)))
      bootstrap-symbol-utf16-unit-count
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-bootstrap-symbol-utf16-unit-count plan (nth args 0)))
      (uniform.runtime/hosted-builtin plan callee args p15-s23-runtime-builtin-operations))
    (catch clojure.lang.ExceptionInfo ex
      (throw ex))
    (catch Exception ex
      (p15-s23-stage2-runtime-fail-builtin-error! plan callee ex)))))

(declare p15-s23-stage2-runtime-execute-instruction)
(declare p15-s23-stage2-runtime-execute-function)
(declare p15-s23-stage2-runtime-artifact-invoke)
(declare p15-s23-stage2-runtime-artifact-function)
(declare p15-s23-stage2-runtime-artifact-concat-function)
(declare p15-s23-stage2-runtime-artifact-println-function)
(declare p15-s23-stage2-runtime-artifact-println-two-function)
