(let [static-rebuild-token (nth __uniform_bootstrap_checked_core_authority_values 0)
      p15-s23-stage2-closed-checked-core-source-artifact-internal __uniform_bootstrap_checked_core_source_helper
      p15-s23-stage2-closed-checked-core-rebuild-internal __uniform_bootstrap_checked_core_rebuild_helper]
(def p15-s23-trusted-carrier-set-classes
  #{"clojure.lang.PersistentHashSet"})

(def p15-s23-trusted-carrier-list-classes
  #{"clojure.lang.PersistentList"
    "clojure.lang.PersistentList$EmptyList"
    "clojure.lang.Cons"})

(def p15-s23-trusted-carrier-scalar-classes
  #{"java.lang.String" "java.lang.Character"
    "java.lang.Long" "java.lang.Integer" "java.lang.Short"
    "java.lang.Byte" "java.lang.Double" "java.lang.Float"
    "java.math.BigInteger" "java.math.BigDecimal"
    "clojure.lang.BigInt" "clojure.lang.Ratio"
    "clojure.lang.Keyword" "clojure.lang.Symbol"
    "java.lang.Boolean"})

(defn- p15-s23-host-native-field
  [field-once value]
  (let [access @field-once]
    (when-let [^java.lang.reflect.Field field @access]
      (try (.get field value)
           (catch IllegalAccessException _ (reset! access nil) nil)
           (catch SecurityException _ (reset! access nil) nil)))))

(defn- p15-s23-host-arraymap-storage-valid?
  [value]
  (let [backing (p15-s23-host-native-field
                 p15-s23-stage2-native-arraymap-field-once value)]
    (and (some? backing) (even? (alength ^objects backing)))))

(defn- p15-s23-host-carrier-header
  [value]
  ;; Only semantic native shape, metadata and comparator facts are read here.
  ;; The runtime's descriptive metric header is deliberately not requested.
  (let [kind (class value)
        tree-map? (identical? clojure.lang.PersistentTreeMap kind)
        tree-set? (identical? clojure.lang.PersistentTreeSet kind)
        set? (or (identical? clojure.lang.PersistentHashSet kind) tree-set?)
        backing (when set?
                  (p15-s23-host-native-field
                   p15-s23-stage2-native-hashset-field-once value))
        backing-kind (class backing)
        supported?
        (cond
          (nil? value) true
          (identical? String kind) true
          (identical? Long kind) true
          (identical? Boolean kind) true
          (identical? clojure.lang.Symbol kind) true
          (identical? clojure.lang.PersistentVector kind) true
          (identical? clojure.lang.PersistentHashMap kind) true
          (identical? clojure.lang.Keyword kind)
          (identical? clojure.lang.Symbol (class (.-sym ^clojure.lang.Keyword value)))
          (identical? clojure.lang.PersistentArrayMap kind)
          (p15-s23-host-arraymap-storage-valid? value)
          (identical? clojure.lang.PersistentHashSet kind)
          (or (identical? clojure.lang.PersistentHashMap backing-kind)
              (and (identical? clojure.lang.PersistentArrayMap backing-kind)
                   (p15-s23-host-arraymap-storage-valid? backing)))
          tree-set?
          (identical? clojure.lang.PersistentTreeMap backing-kind)
          (identical? clojure.lang.PersistentList kind) true
          (identical? clojure.lang.PersistentList$EmptyList kind) true
          (identical? clojure.lang.Cons kind) true
          (identical? Character kind) true
          (identical? Integer kind) true
          tree-map? true
          (identical? clojure.lang.APersistentVector$SubVector kind) true
          (identical? clojure.lang.BigInt kind)
          (or (nil? (.-bipart ^clojure.lang.BigInt value))
              (identical? java.math.BigInteger (class (.-bipart ^clojure.lang.BigInt value))))
          (identical? clojure.lang.Ratio kind)
          (let [num (.-numerator ^clojure.lang.Ratio value)
                den (.-denominator ^clojure.lang.Ratio value)]
            (and (identical? java.math.BigInteger (class num))
                 (identical? java.math.BigInteger (class den))
                 (not (zero? (.signum ^java.math.BigInteger den)))))
          (identical? java.math.BigDecimal kind)
          (identical? java.math.BigInteger (class (.unscaledValue ^java.math.BigDecimal value)))
          (identical? Double kind) true
          (identical? Float kind) true
          (identical? Short kind) true
          (identical? Byte kind) true
          (identical? java.math.BigInteger kind) true
          :else false)]
    (if-not supported?
      [:unsupported false nil]
      [(cond (nil? value) :nil
             (identical? clojure.lang.PersistentList$EmptyList kind) :empty-list
             tree-map? :tree-map
             tree-set? :tree-set
             :else :native)
       (and (instance? clojure.lang.IObj value)
            (some? (.meta ^clojure.lang.IObj value)))
       (when (or tree-map? tree-set?)
         (if (identical? (.comparator ^clojure.lang.Sorted (if tree-set? backing value))
                         clojure.lang.RT/DEFAULT_COMPARATOR)
           :default-comparator :foreign-comparator))])))

(defn p15-s23-trusted-carrier-validation
  "Validate exact native carriers without foreign callbacks or accounting.
  Shared aliases are valid; only an identity on the ancestor path is a cycle."
  ([value sorted-policy]
   (p15-s23-trusted-carrier-validation value sorted-policy :strict-native (java.util.IdentityHashMap.)))
  ([value sorted-policy policy]
   (p15-s23-trusted-carrier-validation value sorted-policy policy (java.util.IdentityHashMap.)))
  ([value sorted-policy policy ^java.util.IdentityHashMap passed]
   (when-not (or (identical? :strict-native policy)
                 (identical? :hosted-initializer policy)
                 (identical? :replay-value policy))
     (throw (IllegalArgumentException. "Unknown native carrier policy")))
   (let [hosted? (identical? :hosted-initializer policy)
         views? (or hosted? (identical? :replay-value policy))
         ^java.util.IdentityHashMap active (java.util.IdentityHashMap.)
         ^java.util.ArrayList stack-items (java.util.ArrayList. 64)
         ^java.util.ArrayList stack-modes (java.util.ArrayList. 64)
         mode-visit (Integer/valueOf 0)
         mode-leave (Integer/valueOf 1)
         mode-tail (Integer/valueOf 2)
         empty-list-class (class clojure.lang.PersistentList/EMPTY)]
     (letfn [(fast-leaf? [x]
               (if (nil? x)
                 true
                 (let [xc (class x)]
                   (or (and (identical? clojure.lang.Keyword xc)
                            (identical? clojure.lang.Symbol
                                        (class (.-sym ^clojure.lang.Keyword x))))
                       (identical? String xc)
                       (identical? Long xc)
                       (identical? Boolean xc)
                       (and (identical? clojure.lang.Symbol xc)
                            (nil? (.meta ^clojure.lang.IObj x)))
                       (identical? Character xc)
                       (identical? Integer xc)
                       (identical? Double xc)
                       (identical? Float xc)
                       (identical? Short xc)
                       (identical? Byte xc)
                       (identical? java.math.BigInteger xc)))))
             (push-visit! [x]
               (when-not (fast-leaf? x)
                 (when-not (and (not (.containsKey active x))
                                (not (and views? (identical? clojure.lang.APersistentVector$SubVector (class x))))
                                (.containsKey passed x))
                   (.add stack-items x)
                   (.add stack-modes mode-visit))))
             (push-leave! [x]
               (.add stack-items x)
               (.add stack-modes mode-leave))
             (push-tail! [x]
               (when-not (nil? x)
                 (.add stack-items x)
                 (.add stack-modes mode-tail)))]
       (when-not (or (fast-leaf? value)
                     (and (not (and views? (identical? clojure.lang.APersistentVector$SubVector (class value))))
                          (.containsKey passed value)))
         (.add stack-items value)
         (.add stack-modes mode-visit))
       (loop []
         (let [sz (.size stack-items)]
           (if (zero? sz)
             {:status :passed}
             (let [idx (unchecked-dec-int sz)
                   item (.remove stack-items idx)
                   mode (.remove stack-modes idx)]
               (if (identical? mode-leave mode)
                 (do (.remove active item)
                     (.put passed item Boolean/TRUE)
                     (recur))
                 (let [tail? (identical? mode-tail mode)
                       item-class (class item)]
                   (cond
                     (and (not tail?) (fast-leaf? item))
                     (recur)

                     (and (not tail?)
                          (not (.containsKey active item))
                          (not (and views? (identical? clojure.lang.APersistentVector$SubVector item-class)))
                          (.containsKey passed item))
                     (recur)

                     (and (not tail?) (identical? clojure.lang.PersistentVector item-class))
                     (let [m (.meta ^clojure.lang.IObj item)]
                       (cond
                         (and (some? m) (not hosted?))
                         {:status :rejected :reason :carrier-metadata :class "clojure.lang.PersistentVector"}
                         (.containsKey active item)
                         {:status :rejected :reason :cyclic-carrier :class "clojure.lang.PersistentVector"}
                         :else
                         (let [^clojure.lang.PersistentVector v item
                               n (.count v)]
                           (.put active item Boolean/TRUE)
                           (push-leave! item)
                           (when (and hosted? (some? m))
                             (push-visit! m))
                           (loop [i 0]
                             (when (< i n)
                               (push-visit! (.nth v i))
                               (recur (unchecked-inc-int i))))
                           (recur))))

                     (and (not tail?) (identical? clojure.lang.PersistentHashMap item-class))
                     (let [m (.meta ^clojure.lang.IObj item)]
                       (cond
                         (and (some? m) (not hosted?))
                         {:status :rejected :reason :carrier-metadata :class "clojure.lang.PersistentHashMap"}
                         (.containsKey active item)
                         {:status :rejected :reason :cyclic-carrier :class "clojure.lang.PersistentHashMap"}
                         :else
                         (let [it (.iterator ^Iterable item)]
                           (.put active item Boolean/TRUE)
                           (push-leave! item)
                           (when (and hosted? (some? m))
                             (push-visit! m))
                           (while (.hasNext it)
                             (let [^java.util.Map$Entry e (.next it)]
                               (push-visit! (.getKey e))
                               (push-visit! (.getValue e))))
                           (recur))))

                     (and (not tail?) (identical? clojure.lang.PersistentArrayMap item-class))
                     (let [backing (p15-s23-host-native-field p15-s23-stage2-native-arraymap-field-once item)]
                       (if-not (and (some? backing) (even? (alength ^objects backing)))
                         {:status :rejected :reason :untrusted-map-class-or-comparator
                          :class "clojure.lang.PersistentArrayMap"}
                         (let [m (.meta ^clojure.lang.IObj item)]
                           (cond
                             (and (some? m) (not hosted?))
                             {:status :rejected :reason :carrier-metadata :class "clojure.lang.PersistentArrayMap"}
                             (.containsKey active item)
                             {:status :rejected :reason :cyclic-carrier :class "clojure.lang.PersistentArrayMap"}
                             :else
                             (let [^objects arr backing
                                   n (alength arr)]
                               (.put active item Boolean/TRUE)
                               (push-leave! item)
                               (when (and hosted? (some? m))
                                 (push-visit! m))
                               (loop [i 0]
                                 (when (< i n)
                                   (push-visit! (aget arr i))
                                   (push-visit! (aget arr (unchecked-inc-int i)))
                                   (recur (unchecked-add-int i 2))))
                               (recur))))))

                     (and (not tail?) (identical? clojure.lang.PersistentHashSet item-class))
                     (let [backing (p15-s23-host-native-field p15-s23-stage2-native-hashset-field-once item)
                           bk (class backing)
                           arr-backing (when (identical? clojure.lang.PersistentArrayMap bk)
                                         (p15-s23-host-native-field p15-s23-stage2-native-arraymap-field-once backing))]
                       (if-not (or (identical? clojure.lang.PersistentHashMap bk)
                                   (and (some? arr-backing) (even? (alength ^objects arr-backing))))
                         {:status :rejected :reason :untrusted-set-class-or-comparator
                          :class "clojure.lang.PersistentHashSet"}
                         (let [m (.meta ^clojure.lang.IObj item)]
                           (cond
                             (and (some? m) (not hosted?))
                             {:status :rejected :reason :carrier-metadata :class "clojure.lang.PersistentHashSet"}
                             (.containsKey active item)
                             {:status :rejected :reason :cyclic-carrier :class "clojure.lang.PersistentHashSet"}
                             :else
                             (do
                               (.put active item Boolean/TRUE)
                               (push-leave! item)
                               (when (and hosted? (some? m))
                                 (push-visit! m))
                               (if (identical? clojure.lang.PersistentHashMap bk)
                                 (let [it (.iterator ^Iterable backing)]
                                   (while (.hasNext it)
                                     (let [^java.util.Map$Entry e (.next it)]
                                       (push-visit! (.getKey e)))))
                                 (let [^objects arr arr-backing
                                       n (alength arr)]
                                   (loop [i 0]
                                     (when (< i n)
                                       (push-visit! (aget arr i))
                                       (recur (unchecked-add-int i 2))))))
                               (recur))))))

                     (or (identical? clojure.lang.PersistentList item-class)
                         (identical? empty-list-class item-class)
                         (identical? clojure.lang.Cons item-class))
                     (let [m (.meta ^clojure.lang.IObj item)]
                       (cond
                         (and (some? m) (not hosted?))
                         {:status :rejected :reason :carrier-metadata :class (.getName item-class)}
                         (.containsKey active item)
                         {:status :rejected :reason :cyclic-carrier :class (.getName item-class)}
                         :else
                         (do
                           (.put active item Boolean/TRUE)
                           (push-leave! item)
                           (when (and hosted? (some? m))
                             (push-visit! m))
                           (when-not (identical? empty-list-class item-class)
                             (if (identical? clojure.lang.Cons item-class)
                               (do
                                 (push-tail! (.more ^clojure.lang.Cons item))
                                 (push-visit! (.first ^clojure.lang.Cons item)))
                               (do
                                 (push-tail! (.next ^clojure.lang.PersistentList item))
                                 (push-visit! (.first ^clojure.lang.PersistentList item)))))
                           (recur))))

                     :else
                     (let [class-name (some-> item-class .getName)
                           [kind metadata? comparator] (p15-s23-host-carrier-header item)
                           list-carrier? (or (identical? clojure.lang.PersistentList item-class)
                                             (identical? empty-list-class item-class)
                                             (identical? clojure.lang.Cons item-class))
                           container? (or (map? item) (vector? item) (set? item) list-carrier?)
                           view? (identical? clojure.lang.APersistentVector$SubVector item-class)
                           tracked? (or container? (and hosted? metadata?))
                           reason
                           (cond
                             (and tail? (not (or (nil? item) list-carrier?)))
                             :untrusted-list-tail-class
                             (map? item)
                             (when-not (and (not= :unsupported kind)
                                            (or (contains? p15-s23-trusted-carrier-map-classes class-name)
                                                (and (= :tree-map kind) (= :default-only sorted-policy)
                                                     (= :default-comparator comparator))))
                               :untrusted-map-class-or-comparator)
                             (vector? item)
                             (when-not (and (not= :unsupported kind)
                                            (or (identical? clojure.lang.PersistentVector item-class)
                                                (and views? view?)))
                               :untrusted-vector-class)
                             (set? item)
                             (when-not (and (not= :unsupported kind)
                                            (or (identical? clojure.lang.PersistentHashSet item-class)
                                                (and (= :tree-set kind) (= :default-only sorted-policy)
                                                     (= :default-comparator comparator))))
                               :untrusted-set-class-or-comparator)
                             (or (list? item) list-carrier?)
                             (when (= :unsupported kind) :untrusted-list-class)
                             (nil? item) nil
                             :else
                             (when (or (= :unsupported kind)
                                       (not (contains? p15-s23-trusted-carrier-scalar-classes class-name)))
                               :untrusted-scalar-class))
                           reason (or reason
                                      (when (and metadata? (not hosted?)) :carrier-metadata)
                                      (when (and views? view?)
                                        (p15-s23-hosted-native-view-reason item active))
                                      (when (and tracked? (.containsKey active item)) :cyclic-carrier))]
                       (if reason
                         {:status :rejected :reason reason :class (or class-name :nil)}
                         (do
                           (when tracked?
                             (.put active item Boolean/TRUE)
                             (push-leave! item))
                           (when (and hosted? metadata?)
                             (push-visit! (.meta ^clojure.lang.IObj item)))
                           (cond
                             (map? item)
                             (reduce-kv (fn [_ k child]
                                          (push-visit! k)
                                          (push-visit! child)
                                          nil)
                                        nil item)
                             (or (vector? item) (set? item))
                             (reduce (fn [_ child]
                                       (push-visit! child)
                                       nil)
                                     nil item))
                           (recur))))))))))))))
  ;; Transitional callers may supply obsolete limits; no accounting is done.
  ([value sorted-policy _maximum-nodes _maximum-depth _maximum-width]
   (p15-s23-trusted-carrier-validation value sorted-policy))))
