(defonce ^:private p15-s23-stage2-verified-native-plan-token (Object.))
(declare ^:private p15-s23-stage2-assert-native-plan!)
(declare ^:private p15-s23-stage2-native-arraymap-backing)
(declare ^:private p15-s23-stage2-native-arraymap-extent)
(declare ^:private p15-s23-stage2-native-hashset-backing)
(declare ^:private p15-s23-stage2-native-carrier-header)
(declare ^:private p15-s23-stage2-hosted-native-data)
(declare ^:private p15-s23-hosted-native-view-reason)

(declare ^:private p15-s23-host-carrier-header)
(declare p15-s23-trusted-carrier-validation)

(defn- p15-s23-stage2-native-nonempty?
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (nil? value) false
      (identical? clojure.lang.PersistentVector c) (pos? (.count ^clojure.lang.PersistentVector value))
      (identical? clojure.lang.PersistentHashMap c) (pos? (.count ^clojure.lang.PersistentHashMap value))
      (identical? clojure.lang.PersistentArrayMap c) (if-some [n (p15-s23-stage2-native-arraymap-extent value)] (pos? n) false)
      (identical? String c) (pos? (.length ^String value))
      (or (identical? clojure.lang.PersistentList c)
          (identical? clojure.lang.Cons c)) true
      (identical? (class clojure.lang.PersistentList/EMPTY) c) false
      :else
      (let [[kind _ extent text-length] (p15-s23-stage2-native-carrier-header plan value)]
        (case kind
          (:vector :map :tree-map :set) (pos? extent)
          :subvector (and (nil? (p15-s23-hosted-native-view-reason value (java.util.IdentityHashMap.)))
                          (pos? extent))
          :string (pos? text-length)
          :list-node true
          false)))))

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
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (identical? clojure.lang.PersistentVector c) (.count ^clojure.lang.PersistentVector value)
      (identical? clojure.lang.PersistentHashMap c) (.count ^clojure.lang.PersistentHashMap value)
      (identical? clojure.lang.PersistentList c) (.count ^clojure.lang.PersistentList value)
      (identical? (class clojure.lang.PersistentList/EMPTY) c) 0
      (identical? clojure.lang.PersistentTreeMap c) (.count ^clojure.lang.PersistentTreeMap value)
      (identical? clojure.lang.PersistentArrayMap c)
      (or (p15-s23-stage2-native-arraymap-extent value)
          (throw (IllegalArgumentException. "native-collection-count requires a native persistent collection")))
      :else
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
          (throw (IllegalArgumentException. "native-collection-count requires a native persistent collection")))))))

(defn- p15-s23-stage2-integer-sign?
  [plan value strictly-positive?]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (identical? Long c)
      (let [v (.longValue ^Long value)]
        (if strictly-positive? (pos? v) (not (neg? v))))
      (identical? Integer c)
      (let [v (.longValue ^Integer value)]
        (if strictly-positive? (pos? v) (not (neg? v))))
      (identical? Short c)
      (let [v (.longValue ^Short value)]
        (if strictly-positive? (pos? v) (not (neg? v))))
      (identical? Byte c)
      (let [v (.longValue ^Byte value)]
        (if strictly-positive? (pos? v) (not (neg? v))))
      (or (identical? clojure.lang.BigInt c)
          (identical? java.math.BigInteger c))
      (let [kind (first (p15-s23-stage2-native-carrier-header plan value))]
        (and (or (identical? :big-int kind) (identical? :big-integer kind))
             (if strictly-positive? (pos? value) (not (neg? value)))))
      :else false)))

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

(defn- p15-s23-stage2-scalar-id-unchecked?
  [value]
  (let [c (class value)]
    (cond
      (nil? value) true
      (or (identical? String c)
          (identical? Long c)
          (identical? Boolean c)
          (identical? Character c)
          (identical? Integer c)
          (identical? Short c)
          (identical? Byte c)
          (identical? java.math.BigInteger c)) true
      (identical? clojure.lang.Keyword c)
      (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword value)))
      (identical? clojure.lang.Symbol c)
      (nil? (.meta ^clojure.lang.IObj value))
      (identical? clojure.lang.BigInt c)
      (let [backing (.-bipart ^clojure.lang.BigInt value)]
        (or (nil? backing) (identical? java.math.BigInteger (class backing))))
      :else false)))

(defn- p15-s23-stage2-scalar-id?
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (p15-s23-stage2-scalar-id-unchecked? value))

(defn- p15-s23-stage2-native-vector?
  [plan values]
  ;; Inspect the physical carrier and its backing links before traversing it.
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class values)]
    (cond
      (identical? clojure.lang.PersistentVector c) true
      (identical? clojure.lang.APersistentVector$SubVector c)
      (nil? (p15-s23-hosted-native-view-reason values (java.util.IdentityHashMap.)))
      :else false)))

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
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [vc (class values)
        ic (class index)]
    (if (and (identical? clojure.lang.PersistentVector vc)
             (or (identical? Long ic) (identical? Integer ic)))
      (let [idx (.longValue ^Number index)]
        (if (and (not (neg? idx)) (< idx (.count ^clojure.lang.PersistentVector values)))
          (.nth ^clojure.lang.PersistentVector values (int idx))
          (throw (IllegalArgumentException.
                  "nth requires a native Vector and an in-bounds Integer index"))))
      (nth values (p15-s23-stage2-native-vector-index plan 'nth values index)))))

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

(defn- p15-s23-stage2-fast-trusted-scalar?
  [value]
  (let [c (class value)]
    (or (nil? value)
        (identical? String c)
        (identical? Long c)
        (identical? Boolean c)
        (and (identical? clojure.lang.Keyword c)
             (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword value))))
        (and (identical? clojure.lang.Symbol c)
             (nil? (.meta ^clojure.lang.IObj value)))
        (identical? Character c)
        (identical? Integer c)
        (identical? Double c)
        (identical? Float c)
        (identical? Short c)
        (identical? Byte c)
        (identical? java.math.BigInteger c))))

(defn- p15-s23-stage2-immutable-trusted-key?
  [value]
  (or (p15-s23-stage2-fast-trusted-scalar? value)
      (and (identical? clojure.lang.PersistentVector (class value))
           (nil? (.meta ^clojure.lang.IObj value))
           (let [^clojure.lang.PersistentVector v value
                 n (.count v)]
             (loop [i 0]
               (if (< i n)
                 (if (p15-s23-stage2-fast-trusted-scalar? (.nth v i))
                   (recur (inc i))
                   false)
                 true))))))

(defn- p15-s23-stage2-trusted-default-only?
  [value]
  (or (p15-s23-stage2-immutable-trusted-key? value)
      (identical? :passed (:status (p15-s23-trusted-carrier-validation value :default-only)))))

(defn- p15-s23-stage2-native-value-kind
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (nil? value) :nil
      (identical? clojure.lang.Keyword c)
      (if (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword value))) :keyword :unsupported)
      (identical? clojure.lang.PersistentVector c) :vector
      (identical? clojure.lang.PersistentHashMap c) :map
      (identical? clojure.lang.PersistentArrayMap c)
      (if (some? (p15-s23-stage2-native-arraymap-backing value)) :map :unsupported)
      (identical? clojure.lang.PersistentTreeMap c) :map
      (identical? String c) :string
      (identical? Long c) :integer
      (identical? Boolean c) :boolean
      (identical? clojure.lang.Symbol c) :symbol
      (or (identical? clojure.lang.PersistentList c)
          (identical? (class clojure.lang.PersistentList/EMPTY) c)
          (identical? clojure.lang.Cons c)) :list
      (identical? clojure.lang.PersistentHashSet c)
      (let [backing (p15-s23-stage2-native-hashset-backing value)
            bk (class backing)]
        (if (or (identical? clojure.lang.PersistentHashMap bk)
                (and (identical? clojure.lang.PersistentArrayMap bk)
                     (some? (p15-s23-stage2-native-arraymap-backing backing))))
          :set :unsupported))
      (or (identical? Integer c)
          (identical? Short c)
          (identical? Byte c)
          (identical? java.math.BigInteger c)) :integer
      (identical? Character c) :character
      (identical? Double c) :float64
      (identical? Float c) :float32
      :else
      (let [kind (first (p15-s23-host-carrier-header value))]
        (cond
          (= :unsupported kind) :unsupported
          (= :nil kind) :nil
          (and (contains? #{clojure.lang.PersistentVector clojure.lang.APersistentVector$SubVector} c)
               (p15-s23-stage2-native-vector? plan value)) :vector
          :else (get p15-s23-native-value-kinds c :unsupported))))))

(defn- p15-s23-stage2-native-traversal-items
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (identical? clojure.lang.PersistentVector c) value
      (identical? (class clojure.lang.PersistentList/EMPTY) c) []
      (identical? clojure.lang.PersistentList c)
      (let [^clojure.lang.PersistentList pl value
            n (.count pl)]
        (if (pos? n)
          (loop [cur pl rem n result (transient [])]
            (let [head (.first ^clojure.lang.PersistentList cur)
                  nxt (.next ^clojure.lang.PersistentList cur)
                  next-result (conj! result head)]
              (if (= 1 rem)
                (if (nil? nxt)
                  (persistent! next-result)
                  (throw (IllegalArgumentException. "native-traversal-items requires an intact native List")))
                (if (and (identical? clojure.lang.PersistentList (class nxt))
                         (= (dec rem) (.count ^clojure.lang.PersistentList nxt)))
                  (recur nxt (dec rem) next-result)
                  (throw (IllegalArgumentException. "native-traversal-items requires an intact native List"))))))
          (throw (IllegalArgumentException. "native-traversal-items requires an intact native List"))))
      :else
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
        []))))

(defn- p15-s23-stage2-native-list-to-set
  [plan values]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class values)]
    (cond
      (and (identical? (class clojure.lang.PersistentList/EMPTY) c)
           (nil? (.meta ^clojure.lang.IObj values)))
      #{}
      (and (identical? clojure.lang.PersistentList c)
           (nil? (.meta ^clojure.lang.IObj values))
           (pos? (.count ^clojure.lang.PersistentList values)))
      (let [^clojure.lang.PersistentList pl values
            n (.count pl)
            fast-res (loop [cur pl rem n acc (transient #{})]
                       (let [head (.first ^clojure.lang.PersistentList cur)
                             nxt (.next ^clojure.lang.PersistentList cur)]
                         (if (p15-s23-stage2-trusted-default-only? head)
                           (let [next-acc (conj! acc head)]
                             (if (= 1 rem)
                               (if (nil? nxt)
                                 (persistent! next-acc)
                                 ::fallback)
                               (if (and (identical? clojure.lang.PersistentList (class nxt))
                                        (= (dec rem) (.count ^clojure.lang.PersistentList nxt)))
                                 (recur nxt (dec rem) next-acc)
                                 ::fallback)))
                           (throw (IllegalArgumentException.
                                   "native-list-to-set requires checked native data members")))))]
        (if (identical? ::fallback fast-res)
          (do
            (when-not (p15-s23-stage2-trusted-default-only? values)
              (throw (IllegalArgumentException. "native-list-to-set requires checked native data members")))
            (into #{} values))
          fast-res))
      :else
      (do
        (when-not (or (identical? clojure.lang.PersistentList c)
                      (identical? (class clojure.lang.PersistentList/EMPTY) c)
                      (identical? clojure.lang.Cons c))
          (throw (IllegalArgumentException. "native-list-to-set requires a native List")))
        (when-not (p15-s23-stage2-trusted-default-only? values)
          (throw (IllegalArgumentException. "native-list-to-set requires checked native data members")))
        (into #{} values)))))

(defn- p15-s23-stage2-native-entry-list-to-map
  [plan entries operation key-valid? key-description]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class entries)]
    (cond
      (identical? (class clojure.lang.PersistentList/EMPTY) c)
      {}
      (and (identical? clojure.lang.PersistentList c)
           (pos? (.count ^clojure.lang.PersistentList entries)))
      (let [^clojure.lang.PersistentList pl entries
            n (.count pl)]
        (loop [cur pl rem n acc (transient {})]
          (let [entry (.first ^clojure.lang.PersistentList cur)
                nxt (.next ^clojure.lang.PersistentList cur)]
            (when-not (if (= 1 rem)
                        (nil? nxt)
                        (and (identical? clojure.lang.PersistentList (class nxt))
                             (= (dec rem) (.count ^clojure.lang.PersistentList nxt))))
              (throw (IllegalArgumentException. "native-traversal-items requires an intact native List")))
            (when-not (and (if (identical? clojure.lang.PersistentVector (class entry))
                             (= 2 (.count ^clojure.lang.PersistentVector entry))
                             (and (p15-s23-stage2-native-vector? plan entry)
                                  (= 2 (count entry))))
                           (key-valid? (nth entry 0)))
              (throw (IllegalArgumentException.
                      (str operation " requires native [" key-description " value] entries"))))
            (let [next-acc (assoc! acc (nth entry 0) (nth entry 1))]
              (if (= 1 rem)
                (persistent! next-acc)
                (recur nxt (dec rem) next-acc))))))
      :else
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
          (into {} items))))))

(defn- p15-s23-stage2-builtin-native-entry-list-to-map
  [plan entries]
  (p15-s23-stage2-native-entry-list-to-map
   plan entries 'native-entry-list-to-map p15-s23-stage2-scalar-id-unchecked? "scalar-key"))

(def ^:private ^ThreadLocal p15-s23-checked-data-map-slots
  ;; 4-way set-associative cache (1024 sets x 4 ways), keyed strictly by
  ;; PersistentHashMap identity via WeakReference (never PersistentArrayMap).
  (ThreadLocal/withInitial
    (reify java.util.function.Supplier
      (get [_] (object-array 4096)))))

(defn- p15-s23-stage2-cached-checked-data-map?
  [m]
  (let [^objects slots (.get p15-s23-checked-data-map-slots)
        base (bit-shift-left (bit-and (System/identityHashCode m) 1023) 2)
        ^java.lang.ref.WeakReference r0 (aget slots base)
        ^java.lang.ref.WeakReference r1 (aget slots (+ base 1))
        ^java.lang.ref.WeakReference r2 (aget slots (+ base 2))
        ^java.lang.ref.WeakReference r3 (aget slots (+ base 3))]
    (or (and r0 (identical? (.get r0) m))
        (and r1 (identical? (.get r1) m))
        (and r2 (identical? (.get r2) m))
        (and r3 (identical? (.get r3) m)))))

(defn- p15-s23-stage2-insert-checked-data-map-slot!
  [m]
  (let [^objects slots (.get p15-s23-checked-data-map-slots)
        base (bit-shift-left (bit-and (System/identityHashCode m) 1023) 2)
        i1 (+ base 1)
        i2 (+ base 2)
        i3 (+ base 3)
        ^java.lang.ref.WeakReference r0 (aget slots base)
        ^java.lang.ref.WeakReference r1 (aget slots i1)
        ^java.lang.ref.WeakReference r2 (aget slots i2)
        ^java.lang.ref.WeakReference r3 (aget slots i3)]
    (cond
      (or (and r0 (identical? (.get r0) m))
          (and r1 (identical? (.get r1) m))
          (and r2 (identical? (.get r2) m))
          (and r3 (identical? (.get r3) m))) nil
      (or (nil? r0) (nil? (.get r0))) (aset slots base (java.lang.ref.WeakReference. m))
      (or (nil? r1) (nil? (.get r1))) (aset slots i1 (java.lang.ref.WeakReference. m))
      (or (nil? r2) (nil? (.get r2))) (aset slots i2 (java.lang.ref.WeakReference. m))
      (or (nil? r3) (nil? (.get r3))) (aset slots i3 (java.lang.ref.WeakReference. m))
      :else
      (do
        (aset slots i3 r2)
        (aset slots i2 r1)
        (aset slots i1 r0)
        (aset slots base (java.lang.ref.WeakReference. m))))))

(defn- p15-s23-stage2-mark-checked-data-map-keys!
  [plan m]
  (when (and (identical? clojure.lang.PersistentHashMap (class m))
             (> (.count ^clojure.lang.PersistentHashMap m) 16))
    (p15-s23-stage2-insert-checked-data-map-slot! m))
  m)

(defn- p15-s23-stage2-checked-data-map-keys?
  [plan m]
  (let [c (class m)]
    (if (identical? clojure.lang.PersistentHashMap c)
      (if (p15-s23-stage2-cached-checked-data-map? m)
        true
        (let [cnt (.count ^clojure.lang.PersistentHashMap m)
              it (.iterator ^Iterable m)]
          (loop [cache-eligible (if (> cnt 16) 1 0)]
            (if (.hasNext it)
              (let [^java.util.Map$Entry e (.next it)
                    k (.getKey e)]
                (if (p15-s23-stage2-immutable-trusted-key? k)
                  (recur cache-eligible)
                  (if (= :passed (:status (p15-s23-trusted-carrier-validation k :default-only)))
                    (recur 0)
                    false)))
              (do
                (when (= 1 cache-eligible)
                  (p15-s23-stage2-insert-checked-data-map-slot! m))
                true)))))
      (every? p15-s23-stage2-trusted-default-only? (keys m)))))

(defn- p15-s23-stage2-builtin-native-data-entry-list-to-map
  [plan entries]
  (let [m (p15-s23-stage2-native-entry-list-to-map
           plan entries 'native-data-entry-list-to-map p15-s23-stage2-trusted-default-only? "checked-data-key")]
    (when (and (identical? clojure.lang.PersistentHashMap (class m))
               (> (.count ^clojure.lang.PersistentHashMap m) 16)
               (every? p15-s23-stage2-immutable-trusted-key? (keys m)))
      (p15-s23-stage2-mark-checked-data-map-keys! plan m))
    m))

(defn- p15-s23-stage2-native-hash-or-array-map?
  [value]
  (let [c (class value)]
    (or (identical? clojure.lang.PersistentHashMap c)
        (and (identical? clojure.lang.PersistentArrayMap c)
             (some? (p15-s23-stage2-native-arraymap-backing value))))))

(defn- p15-s23-stage2-native-data-map-insert-missing
  [plan entry]
  (when-not (and (p15-s23-stage2-native-vector? plan entry) (= 3 (count entry)))
    (throw (IllegalArgumentException. "native-data-map-insert-missing requires a native [Map key value] entry")))
  (let [index (nth entry 0)
        key (nth entry 1)
        value (nth entry 2)]
    (when-not (and (p15-s23-stage2-native-hash-or-array-map? index)
                   (p15-s23-stage2-trusted-default-only? key)
                   (p15-s23-stage2-checked-data-map-keys? plan index))
      (throw (IllegalArgumentException.
              "native-data-map-insert-missing requires a native hash or array Map with checked data keys")))
    (if-let [existing (find index key)]
      [true (val existing) index]
      (let [updated (assoc index key value)]
        (when (and (identical? clojure.lang.PersistentHashMap (class updated))
                   (p15-s23-stage2-immutable-trusted-key? key)
                   (or (p15-s23-stage2-cached-checked-data-map? index)
                       (and (<= (count index) 16)
                            (every? p15-s23-stage2-immutable-trusted-key? (keys index)))))
          (p15-s23-stage2-mark-checked-data-map-keys! plan updated))
        [false nil updated]))))

(defn- p15-s23-stage2-native-data-map-assoc
  [plan entry]
  (when-not (and (p15-s23-stage2-native-vector? plan entry) (= 3 (count entry)))
    (throw (IllegalArgumentException. "native-data-map-assoc requires a native [Map key value] entry")))
  (let [index (nth entry 0)
        key (nth entry 1)
        value (nth entry 2)]
    (when-not (and (p15-s23-stage2-native-hash-or-array-map? index)
                   (p15-s23-stage2-trusted-default-only? key)
                   (p15-s23-stage2-checked-data-map-keys? plan index))
      (throw (IllegalArgumentException.
              "native-data-map-assoc requires a native hash or array Map with checked data keys")))
    (let [updated (assoc index key value)]
      (when (and (identical? clojure.lang.PersistentHashMap (class updated))
                 (p15-s23-stage2-immutable-trusted-key? key)
                 (or (p15-s23-stage2-cached-checked-data-map? index)
                     (and (<= (count index) 16)
                          (every? p15-s23-stage2-immutable-trusted-key? (keys index)))))
        (p15-s23-stage2-mark-checked-data-map-keys! plan updated))
      updated)))

(defn- p15-s23-stage2-native-first-datum
  [plan values]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class values)]
    (cond
      (identical? clojure.lang.PersistentVector c)
      (if (pos? (.count ^clojure.lang.PersistentVector values))
        (.nth ^clojure.lang.PersistentVector values 0)
        (throw (IllegalArgumentException. "expected a nonempty native List or Vector")))
      (identical? clojure.lang.PersistentList c)
      (.first ^clojure.lang.PersistentList values)
      (identical? clojure.lang.Cons c)
      (.first ^clojure.lang.Cons values)
      :else
      (let [[kind _ extent _ list-head] (p15-s23-stage2-native-carrier-header plan values)]
        (cond
          (= :list-node kind) list-head
          (and (p15-s23-stage2-native-vector? plan values) (pos? extent)) (nth values 0)
          :else (throw (IllegalArgumentException. "expected a nonempty native List or Vector")))))))

(defn- p15-s23-stage2-native-first-map
  [plan values]
  (let [head (p15-s23-stage2-native-first-datum plan values)
        hc (class head)]
    (when-not (or (identical? clojure.lang.PersistentHashMap hc)
                  (identical? clojure.lang.PersistentTreeMap hc)
                  (and (identical? clojure.lang.PersistentArrayMap hc)
                       (some? (p15-s23-stage2-native-arraymap-backing head))))
      (throw (IllegalArgumentException. "native-first-map requires a native Map head")))
    head))

(defn- p15-s23-stage2-native-rest-list
  [plan values]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class values)]
    (cond
      (identical? (class clojure.lang.PersistentList/EMPTY) c) '()
      (identical? clojure.lang.PersistentList c)
      (let [^clojure.lang.PersistentList pl values
            extent (.count pl)
            tail (.next pl)]
        (if (= 1 extent)
          '()
          (if (and (identical? clojure.lang.PersistentList (class tail))
                   (= (dec extent) (.count ^clojure.lang.PersistentList tail)))
            tail
            (throw (IllegalArgumentException. "native-rest-list requires an intact native List tail")))))
      (identical? clojure.lang.PersistentVector c)
      (p15-s23-seed-readable-normalized-rest values)
      :else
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
          (throw (IllegalArgumentException. "native-rest-list requires a native List or Vector")))))))

(defn- p15-s23-stage2-native-list-prepend-vector
  [plan suffix items]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [sc (class suffix)
        ic (class items)]
    (if (and (or (identical? (class clojure.lang.PersistentList/EMPTY) sc)
                 (and (identical? clojure.lang.PersistentList sc)
                      (pos? (.count ^clojure.lang.PersistentList suffix))))
             (identical? clojure.lang.PersistentVector ic))
      (let [^clojure.lang.PersistentVector v items]
        (loop [index (dec (.count v)) result suffix]
          (if (neg? index) result
            (recur (dec index) (conj result (.nth v index))))))
      (let [[kind _ extent] (p15-s23-stage2-native-carrier-header plan suffix)]
        (when-not (and (or (= :empty-list kind)
                           (and (= :list-node kind) (integer? extent) (pos? extent)))
                       (p15-s23-stage2-native-vector? plan items))
          (throw (IllegalArgumentException. "native-list-prepend-vector requires a native List and Vector")))
        (loop [index (dec (count items)) result suffix]
          (if (neg? index) result
            (recur (dec index) (conj result (nth items index)))))))))

(defn- p15-s23-stage2-scalar-id-vector?
  [plan values]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (if (identical? clojure.lang.PersistentVector (class values))
    (let [^clojure.lang.PersistentVector v values
          n (.count v)]
      (loop [i 0]
        (if (< i n)
          (if (p15-s23-stage2-scalar-id-unchecked? (.nth v i))
            (recur (inc i))
            false)
          true)))
    (and (p15-s23-stage2-native-vector? plan values)
         (every? p15-s23-stage2-scalar-id-unchecked? values))))

(defn- p15-s23-stage2-sha256-id?
  [plan value]
  (and (= :string (first (p15-s23-stage2-native-carrier-header plan value)))
       (some? (re-matches #"sha256:[0-9a-f]{64}" value))))

(defn- p15-s23-stage2-scalar-id-member?
  [plan values needle]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (if (identical? clojure.lang.PersistentVector (class values))
    (let [^clojure.lang.PersistentVector v values
          n (.count v)]
      (when-not (p15-s23-stage2-scalar-id-unchecked? needle)
        (throw (IllegalArgumentException. "scalar-id-member? requires a native Vector and scalar IDs")))
      (loop [i 0 found? false]
        (if (< i n)
          (let [elem (.nth v i)]
            (if (p15-s23-stage2-scalar-id-unchecked? elem)
              (recur (inc i) (or found? (= needle elem)))
              (throw (IllegalArgumentException. "scalar-id-member? requires a native Vector and scalar IDs"))))
          found?)))
    (do
      (when-not (and (p15-s23-stage2-scalar-id? plan needle)
                     (p15-s23-stage2-scalar-id-vector? plan values))
        (throw (IllegalArgumentException. "scalar-id-member? requires a native Vector and scalar IDs")))
      (boolean (some #(= needle %) values)))))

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
  (let [[map-kind _ map-count] (p15-s23-stage2-native-carrier-header plan value)
        [set-kind _ set-count] (p15-s23-stage2-native-carrier-header plan expected)]
    (and (or (identical? :map map-kind) (identical? :tree-map map-kind))
         (identical? :set set-kind)
         (= map-count set-count)
         (let [^java.util.Iterator exp-it (.iterator ^Iterable expected)]
           (loop []
             (if (.hasNext exp-it)
               (let [k (.next exp-it)]
                 (if (and (identical? clojure.lang.Keyword (class k))
                          (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword k))))
                   (recur)
                   false))
               true)))
         (let [^java.util.Iterator map-it (.iterator ^Iterable value)]
           (loop []
             (if (.hasNext map-it)
               (let [^java.util.Map$Entry e (.next map-it)
                     k (.getKey e)]
                 (if (and (identical? clojure.lang.Keyword (class k))
                          (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword k)))
                          (contains? expected k))
                   (recur)
                   false))
               true))))))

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
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (let [c (class value)]
    (cond
      (identical? clojure.lang.PersistentArrayMap c)
      (let [^objects backing (p15-s23-stage2-native-arraymap-backing value)]
        (when (nil? backing)
          (throw (IllegalArgumentException. "native-map-entry-list requires a native persistent Map")))
        (loop [i (- (alength backing) 2) acc '()]
          (if (neg? i)
            acc
            (recur (- i 2) (conj acc [(aget backing i) (aget backing (inc i))])))))
      (or (identical? clojure.lang.PersistentHashMap c)
          (identical? clojure.lang.PersistentTreeMap c))
      (let [^clojure.lang.PersistentVector pairs
            (loop [entries (seq value) acc (transient [])]
              (if entries
                (let [^java.util.Map$Entry e (first entries)]
                  (recur (next entries) (conj! acc [(.getKey e) (.getValue e)])))
                (persistent! acc)))]
        (loop [i (dec (.count pairs)) acc '()]
          (if (neg? i)
            acc
            (recur (dec i) (conj acc (.nth pairs i))))))
      :else
      (throw (IllegalArgumentException. "native-map-entry-list requires a native persistent Map")))))

(defn- p15-s23-stage2-native-map-keyword-val
  [plan operation value expected]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (identical? clojure.lang.Keyword (class expected))
                 (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword expected))))
    (throw (IllegalArgumentException. (str operation " requires a native Map and Keyword"))))
  (let [vc (class value)]
    (cond
      (identical? clojure.lang.PersistentArrayMap vc)
      (let [^objects backing (p15-s23-stage2-native-arraymap-backing value)]
        (when (nil? backing)
          (throw (IllegalArgumentException. (str operation " requires a native Map and Keyword"))))
        (let [n (alength backing)]
          (loop [i 0]
            (when (< i n)
              (let [stored (aget backing i)]
                (if (or (identical? expected stored)
                        (and (identical? clojure.lang.Keyword (class stored))
                             (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored)))
                             (= expected stored)))
                  (aget backing (inc i))
                  (recur (+ i 2))))))))

      (identical? clojure.lang.PersistentHashMap vc)
      (let [^clojure.lang.PersistentHashMap hm value]
        (if (or (> (.count hm) 16)
                (p15-s23-stage2-cached-checked-data-map? hm))
          (if (p15-s23-stage2-checked-data-map-keys? plan hm)
            (when-let [e (find hm expected)]
              (let [stored (key e)]
                (when (and (identical? clojure.lang.Keyword (class stored))
                           (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored))))
                  (val e))))
            (let [it (.iterator hm)]
              (loop []
                (when (.hasNext it)
                  (let [^java.util.Map$Entry e (.next it)
                        stored (.getKey e)]
                    (if (or (identical? expected stored)
                            (and (identical? clojure.lang.Keyword (class stored))
                                 (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored)))
                                 (= expected stored)))
                      (.getValue e)
                      (recur)))))))
          (let [it (.iterator hm)]
            (loop []
              (when (.hasNext it)
                (let [^java.util.Map$Entry e (.next it)
                      stored (.getKey e)]
                  (if (or (identical? expected stored)
                          (and (identical? clojure.lang.Keyword (class stored))
                               (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored)))
                               (= expected stored)))
                    (.getValue e)
                    (recur))))))))

      (identical? clojure.lang.PersistentTreeMap vc)
      (some-> (some (fn [entry]
                      (let [stored (key entry)]
                        (when (and (identical? clojure.lang.Keyword (class stored))
                                   (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword stored)))
                                   (= expected stored))
                          entry)))
                    value)
              val)

      :else
      (throw (IllegalArgumentException. (str operation " requires a native Map and Keyword"))))))

(defn- p15-s23-stage2-native-map-datum
  [plan value expected]
  (p15-s23-stage2-native-map-keyword-val plan 'native-map-datum value expected))

(defn- p15-s23-stage2-native-map-ordinal
  [plan value expected]
  (let [ordinal (p15-s23-stage2-native-map-keyword-val plan 'native-map-ordinal value expected)]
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
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (let [module (:module plan)]
      (when-not (and (true? (:compiler-artifact-plan? plan))
                     (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                     (= :meta (:profile module))
                     (= :jvm (:target module)))
        (throw (IllegalArgumentException.
                "bootstrap-native-identical? requires a compiler-artifact meta/JVM plan")))))
  (identical? left right))

(declare p15-s23-c11-mir-digest)
(declare c-backend-canonical-value)

(defn p15-s23-stage2-native-string-utf8-bytes
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (let [module (:module plan)]
      (when-not (and (true? (:compiler-artifact-plan? plan))
                     (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                     (= :meta (:profile module))
                     (= :jvm (:target module)))
        (throw (IllegalArgumentException.
                "native-string-utf8-bytes requires a compiler-artifact meta/JVM plan")))))
  (when-not (string? value)
    (throw (IllegalArgumentException.
            "native-string-utf8-bytes requires a native String")))
  (let [^bytes bs (.getBytes ^String value java.nio.charset.StandardCharsets/UTF_8)
        n (alength bs)]
    (loop [i 0 acc (transient [])]
      (if (= i n)
        (persistent! acc)
        (recur (inc i) (conj! acc (long (bit-and (int (aget bs i)) 0xff))))))))

(defn p15-s23-stage2-native-codepoints-to-string
  [_plan cps]
  (let [^StringBuilder sb (StringBuilder.)]
    (doseq [cp cps]
      (.appendCodePoint sb (int cp)))
    (.toString sb)))

(defn p15-s23-stage2-native-codepoints-to-keyword
  [plan cps]
  (keyword (p15-s23-stage2-native-codepoints-to-string plan cps)))

(defn p15-s23-stage2-native-codepoints-to-symbol
  [plan cps]
  (symbol (p15-s23-stage2-native-codepoints-to-string plan cps)))

(defn p15-s23-stage2-native-codepoint-to-char
  [_plan cp]
  (char (int cp)))

(defn p15-s23-stage2-native-to-edn-str
  [_plan value]
  (pr-str value))

(defn p15-s23-stage2-native-canonical-edn-str
  [_plan value]
  (let [^java.io.StringWriter sw (java.io.StringWriter.)]
    (binding [*out* sw *print-namespace-maps* true]
      (pr (c-backend-canonical-value value)))
    (.toString sw)))

(defn p15-s23-stage2-native-sha256-hex
  [_plan value]
  (when-not (string? value)
    (throw (IllegalArgumentException. "native-sha256-hex requires a String")))
  (digest/sha256-hex value))

(defn p15-s23-stage2-native-canonical-sha256-id
  [_plan value]
  (p15-s23-c11-mir-digest value))

(defn p15-s23-stage2-native-driver-only-0
  [_plan]
  (throw (ex-info "native-cli-args is only executable in native LLVM binaries"
                  {:builtin 'native-cli-args})))

(defn p15-s23-stage2-native-driver-only-1
  [builtin]
  (fn [_plan _a]
    (throw (ex-info (str builtin " is only executable in native LLVM binaries")
                    {:builtin builtin}))))

(defn p15-s23-stage2-native-driver-only-2
  [builtin]
  (fn [_plan _a _b]
    (throw (ex-info (str builtin " is only executable in native LLVM binaries")
                    {:builtin builtin}))))

(defn p15-s23-stage2-native-driver-only-3
  [builtin]
  (fn [_plan _a _b _c]
    (throw (ex-info (str builtin " is only executable in native LLVM binaries")
                    {:builtin builtin}))))

(defn- p15-s23-stage2-bootstrap-symbol-utf16-unit-count
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (let [module (:module plan)]
      (when-not (and (true? (:compiler-artifact-plan? plan))
                     (= :uniform/stage2-compiler-artifact-plan (:kind plan))
                     (= :meta (:profile module))
                     (= :jvm (:target module)))
        (throw (IllegalArgumentException.
                "bootstrap-symbol-utf16-unit-count requires a compiler-artifact meta/JVM plan")))))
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

(defn- p15-s23-stage2-builtin-unqualified-symbol?
  [plan v]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (and (identical? clojure.lang.Symbol (class v))
       (let [^clojure.lang.Symbol s v
             nm (.getName s)]
         (and (nil? (.getNamespace s))
              (some? nm)
              (not (.contains nm "/"))))))

(defn- p15-s23-stage2-builtin-qualified-symbol-match-entry?
  [plan v]
  (and (p15-s23-stage2-native-vector? plan v)
       (= 3 (count v))
       (p15-s23-stage2-trusted-default-only? v)
       (let [ref-sym (nth v 0)
             qualifier (nth v 1)
             local-name (nth v 2)]
         (and (symbol? ref-sym)
              (symbol? qualifier)
              (symbol? local-name)
              (= (str qualifier "/" local-name) (str ref-sym))))))

(defn- p15-s23-stage2-builtin-canonical-signed-integer-string?
  [plan v]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (and (string? v)
       (boolean (re-matches #"(?s)\A(?:0|-?[1-9][0-9]*)\z" ^String v))))

(defn- p15-s23-stage2-builtin-nonnegative-integer?
  [plan v]
  (p15-s23-stage2-integer-sign? plan v false))

(defn- p15-s23-stage2-builtin-positive-integer?
  [plan v]
  (p15-s23-stage2-integer-sign? plan v true))

(defn- p15-s23-stage2-exact-int?
  [plan x]
  (let [c (class x)]
    (if (or (identical? Long c)
            (identical? Integer c)
            (identical? Short c)
            (identical? Byte c)
            (identical? java.math.BigInteger c))
      true
      (= :integer (p15-s23-stage2-native-value-kind plan x)))))

(defn- p15-s23-stage2-builtin-exact-integer-add
  [plan left right]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (p15-s23-stage2-exact-int? plan left)
                 (p15-s23-stage2-exact-int? plan right))
    (throw (IllegalArgumentException. "exact-integer-add requires two native exact Integers")))
  (+' left right))

(defn- p15-s23-stage2-builtin-exact-integer-subtract
  [plan left right]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (p15-s23-stage2-exact-int? plan left)
                 (p15-s23-stage2-exact-int? plan right))
    (throw (IllegalArgumentException. "exact-integer-subtract requires two native exact Integers")))
  (-' left right))

(defn- p15-s23-stage2-builtin-exact-integer-multiply
  [plan left right]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (p15-s23-stage2-exact-int? plan left)
                 (p15-s23-stage2-exact-int? plan right))
    (throw (IllegalArgumentException. "exact-integer-multiply requires two native exact Integers")))
  (*' left right))

(defn- p15-s23-stage2-builtin-nonnegative-integer-quotient
  [plan left right]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (p15-s23-stage2-exact-int? plan left)
                 (p15-s23-stage2-exact-int? plan right))
    (throw (IllegalArgumentException. "nonnegative-integer-quotient requires two native exact Integers")))
  (if (and (not (neg? left)) (pos? right))
    (quot left right)
    (throw (IllegalArgumentException.
            "nonnegative-integer-quotient requires a nonnegative dividend and a positive divisor"))))

(defn- p15-s23-stage2-builtin-native-data-equal?
  [plan a b]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (when-not (and (p15-s23-stage2-trusted-default-only? a)
                 (p15-s23-stage2-trusted-default-only? b))
    (throw (IllegalArgumentException. "native-data-equal? requires two checked native data values")))
  (= a b))

(defn- p15-s23-stage2-builtin-native-vector-ordinal
  [plan values index]
  (let [ordinal (p15-s23-stage2-native-vector-nth plan values index)]
    (when-not (p15-s23-stage2-integer-sign? plan ordinal false)
      (throw (IllegalArgumentException. "native-vector-ordinal requires a stored native nonnegative Integer")))
    ordinal))

(defn- p15-s23-stage2-builtin-native-datum-list
  [plan value]
  (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
  (list value))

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
      unqualified-symbol?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-builtin-unqualified-symbol? plan (nth args 0)))
      qualified-symbol-match-entry?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-builtin-qualified-symbol-match-entry? plan (nth args 0)))
      canonical-signed-integer-string?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-builtin-canonical-signed-integer-string? plan (nth args 0)))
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
          (p15-s23-stage2-native-map-datum plan (nth args 0) (nth args 1)))
      native-scalar-map-values
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (p15-s23-stage2-native-scalar-map-values plan (nth args 0) (nth args 1)))
      native-data-equal?
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          (when-not (identical? plan p15-s23-stage2-verified-native-plan-token)
    (p15-s23-stage2-assert-native-plan! plan))
          (when-not (and (p15-s23-stage2-trusted-default-only? (nth args 0))
                         (p15-s23-stage2-trusted-default-only? (nth args 1)))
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
          (p15-s23-stage2-mark-checked-data-map-keys!
           plan
           (p15-s23-stage2-native-entry-list-to-map
            plan (nth args 0) callee
            #(= :passed (:status (p15-s23-trusted-carrier-validation % :default-only)))
            "checked-data-key")))
      native-vector-replace
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-vector-replace plan (nth args 0)))
      native-data-map-insert-missing
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-data-map-insert-missing plan (nth args 0)))
      native-data-map-assoc
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-data-map-assoc plan (nth args 0)))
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
      native-string-utf8-bytes
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-string-utf8-bytes plan (nth args 0)))
      bootstrap-symbol-utf16-unit-count
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-bootstrap-symbol-utf16-unit-count plan (nth args 0)))
      native-to-edn-str
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-to-edn-str plan (nth args 0)))
      native-canonical-edn-str
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-canonical-edn-str plan (nth args 0)))
      native-sha256-hex
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-sha256-hex plan (nth args 0)))
      native-canonical-sha256-id
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-canonical-sha256-id plan (nth args 0)))
      native-codepoints->string
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-codepoints-to-string plan (nth args 0)))
      native-codepoints->keyword
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-codepoints-to-keyword plan (nth args 0)))
      native-codepoints->symbol
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-codepoints-to-symbol plan (nth args 0)))
      native-codepoint->char
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          (p15-s23-stage2-native-codepoint-to-char plan (nth args 0)))
      native-cli-args
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 0)
          (p15-s23-stage2-native-driver-only-0 plan))
      (native-cap-fs-read-grant native-cap-fs-write-grant native-cap-exec-grant)
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 1)
          ((p15-s23-stage2-native-driver-only-1 callee) plan (nth args 0)))
      (native-cap-read-file native-cap-exec)
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 2)
          ((p15-s23-stage2-native-driver-only-2 callee) plan (nth args 0) (nth args 1)))
      native-cap-write-file
      (do (p15-s23-stage2-runtime-assert-exact-arity! plan callee args 3)
          ((p15-s23-stage2-native-driver-only-3 callee) plan (nth args 0) (nth args 1) (nth args 2)))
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
