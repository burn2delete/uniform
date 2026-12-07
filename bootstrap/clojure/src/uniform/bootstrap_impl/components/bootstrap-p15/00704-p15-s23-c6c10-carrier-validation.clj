

(defn p15-s23-c6c10-carrier-validation
  [source-path value]
  (let [^java.util.IdentityHashMap active (java.util.IdentityHashMap.)
        ^java.util.IdentityHashMap passed (java.util.IdentityHashMap.)
        ^java.util.ArrayList stack-items (java.util.ArrayList. 64)
        ^java.util.ArrayList stack-modes (java.util.ArrayList. 64)
        mode-visit (Integer/valueOf 0)
        mode-leave (Integer/valueOf 1)]
    (letfn [(fast-scalar-ok? [x]
              (if (nil? x)
                true
                (let [xc (class x)]
                  (cond
                    (identical? clojure.lang.Keyword xc)
                    (and (identical? clojure.lang.Symbol
                                     (class (.-sym ^clojure.lang.Keyword x)))
                         (or (.containsKey passed x)
                             (when (let [ns (namespace ^clojure.lang.Keyword x)
                                         nm (name ^clojure.lang.Keyword x)]
                                     (and (some? nm)
                                          (or (nil? ns) (p15-s23-c6c10-valid-unicode-string? ns))
                                          (p15-s23-c6c10-valid-unicode-string? nm)))
                               (.put passed x Boolean/TRUE)
                               true)))
                    (identical? String xc)
                    (p15-s23-c6c10-valid-unicode-string? ^String x)
                    :else
                    (or (identical? Long xc)
                        (identical? Boolean xc)
                        (identical? Double xc)
                        (identical? Integer xc)
                        (identical? Short xc)
                        (identical? Byte xc)
                        (identical? java.math.BigInteger xc))))))
            (push-visit! [x]
              (when-not (or (fast-scalar-ok? x)
                            (and (not (.containsKey active x))
                                 (.containsKey passed x)))
                (.add stack-items x)
                (.add stack-modes mode-visit)))
            (push-leave! [x]
              (.add stack-items x)
              (.add stack-modes mode-leave))]
      (push-visit! value)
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
                (let [item-class (class item)]
                  (cond
                    (fast-scalar-ok? item)
                    (recur)

                    (and (not (.containsKey active item))
                         (.containsKey passed item))
                    (recur)

                    (and (identical? clojure.lang.PersistentVector item-class)
                         (nil? (.meta ^clojure.lang.IObj item)))
                    (if (.containsKey active item)
                      (p15-s23-c6c10-host-fail!
                       "C6-VERIFY" source-path :cyclic-input-carrier {})
                      (let [^clojure.lang.PersistentVector v item
                            n (.count v)]
                        (.put active item Boolean/TRUE)
                        (push-leave! item)
                        (loop [i (unchecked-dec-int n)]
                          (when (>= i 0)
                            (push-visit! (.nth v i))
                            (recur (unchecked-dec-int i))))
                        (recur)))

                    (and (identical? clojure.lang.PersistentHashMap item-class)
                         (nil? (.meta ^clojure.lang.IObj item)))
                    (if (.containsKey active item)
                      (p15-s23-c6c10-host-fail!
                       "C6-VERIFY" source-path :cyclic-input-carrier {})
                      (let [it (.iterator ^Iterable item)]
                        (.put active item Boolean/TRUE)
                        (push-leave! item)
                        (while (.hasNext it)
                          (let [^java.util.Map$Entry e (.next it)]
                            (push-visit! (.getValue e))
                            (push-visit! (.getKey e))))
                        (recur)))

                    (and (identical? clojure.lang.PersistentArrayMap item-class)
                         (nil? (.meta ^clojure.lang.IObj item))
                         (let [backing (p15-s23-host-native-field
                                        p15-s23-stage2-native-arraymap-field-once item)]
                           (and (some? backing) (even? (alength ^objects backing)))))
                    (if (.containsKey active item)
                      (p15-s23-c6c10-host-fail!
                       "C6-VERIFY" source-path :cyclic-input-carrier {})
                      (let [^objects arr (p15-s23-host-native-field
                                          p15-s23-stage2-native-arraymap-field-once item)
                            n (alength arr)]
                        (.put active item Boolean/TRUE)
                        (push-leave! item)
                        (loop [i (- n 2)]
                          (when (>= i 0)
                            (push-visit! (aget arr (unchecked-inc-int i)))
                            (push-visit! (aget arr i))
                            (recur (- i 2))))
                        (recur)))

                    :else
                    (let [{:keys [children]}
                          (try (p15-s23-c6c10-canonical-carrier source-path item)
                               (catch clojure.lang.ExceptionInfo error
                                 (let [data (ex-data error)
                                       missing (:missing-fact data)
                                       input-missing
                                       (case missing
                                         :metadata-free-canonical-value :metadata-free-input-carrier
                                         :record-free-canonical-value :record-free-input-carrier
                                         (:exact-persistent-vector-class :exact-persistent-map-class
                                          :exact-persistent-set-class :exact-persistent-list-class)
                                         :exact-persistent-carrier-class
                                         :canonical-value-domain :input-carrier-value-domain
                                         :cyclic-canonical-carrier :cyclic-input-carrier
                                         missing)]
                                   (p15-s23-c6c10-host-fail!
                                    "C6-VERIFY" source-path input-missing (:subject data)))))]
                      (if children
                        (do
                          (when (.containsKey active item)
                            (p15-s23-c6c10-host-fail!
                             "C6-VERIFY" source-path :cyclic-input-carrier {}))
                          (.put active item Boolean/TRUE)
                          (push-leave! item)
                          (loop [i (unchecked-dec-int (count children))]
                            (when (>= i 0)
                              (push-visit! (nth children i))
                              (recur (unchecked-dec-int i))))
                          (recur))
                        (do
                          (cond
                            (or (nil? item) (boolean? item) (integer? item) (ratio? item)
                                (instance? java.math.BigDecimal item) (instance? Double item)) nil
                            (instance? Float item)
                            (p15-s23-c6c10-host-fail!
                             "C6-VERIFY" source-path :input-carrier-value-domain
                             {:class (.getName (class item))})
                            (or (keyword? item) (symbol? item))
                            (do (when-let [namespace (namespace item)]
                                  (p15-s23-c6c10-require-unicode-string! source-path namespace))
                                (if-let [name (name item)]
                                  (p15-s23-c6c10-require-unicode-string! source-path name)
                                  (p15-s23-c6c10-host-fail!
                                   "C6-VERIFY" source-path :input-carrier-value-domain {})))
                            :else (p15-s23-c6c10-canonical-scalar-form source-path item))
                          (recur))))))))))))))

(defn p15-s23-c6c10-path-neutral-value
  "Strip host IObj metadata without rewriting any semantic value.  Physical
  provenance is normalized only by schema-specific helpers below; key-name or
  global scalar rewriting would corrupt valid user maps and source strings."
  [source-content-hash value]
  (letfn [(neutral [item]
            (cond
              (or (nil? item)
                  (identical? clojure.lang.Keyword (class item))
                  (identical? String (class item))
                  (identical? Long (class item))
                  (identical? Boolean (class item)))
              item

              (record? item)
              (p15-s23-c6c10-host-fail!
               "C6-VERIFY" source-content-hash
               :record-free-private-input-projection
               {:class (.getName (class item))})

              (map? item)
              (or
               (when (or (identical? clojure.lang.PersistentArrayMap (class item))
                         (identical? clojure.lang.PersistentHashMap (class item)))
                 (reduce-kv
                  (fn [result key child]
                    (let [nk (neutral key)]
                      (if (identical? key nk)
                        (let [nc (neutral child)]
                          (if (identical? child nc) result (assoc result key nc)))
                        (reduced nil))))
                  (if (.meta ^clojure.lang.IObj item) (with-meta item nil) item)
                  item))
               (into {}
                     (map (fn [[key child]]
                            [(neutral key) (neutral child)]))
                     item))

              (identical? clojure.lang.PersistentVector (class item))
              (reduce-kv
               (fn [result idx child]
                 (let [nc (neutral child)]
                   (if (identical? child nc) result (assoc result idx nc))))
               (if (.meta ^clojure.lang.IObj item) (with-meta item nil) item)
               item)

              (vector? item) (mapv neutral item)
              (set? item) (into #{} (map neutral) item)
              (list? item) (apply list (map neutral item))
              (and (instance? clojure.lang.IObj item) (some? (meta item)))
              (with-meta item nil)
              :else item))]
    (neutral value)))

(defn p15-s23-c6c10-literal-scalar-descriptor
  "Return a lossless canonical digest descriptor for a host numeric value
  that C2 can retain at a genuine literal position.  This does not broaden
  the strict canonical value domain: callers must authenticate the descriptor
  against fresh C2 literal-decoding records before substituting it."
  [value]
  (cond
    (instance? Double value)
    {:kind :uniform/ieee-754-binary64-literal
     :raw-bits (format "%016x"
                       (Double/doubleToRawLongBits ^Double value))}

    (instance? java.math.BigDecimal value)
    {:kind :uniform/arbitrary-decimal-literal
     :unscaled-value (.toString
                      (.unscaledValue ^java.math.BigDecimal value))
     :scale (.scale ^java.math.BigDecimal value)}

    (ratio? value)
    {:kind :uniform/exact-ratio-literal
     :numerator (.toString (biginteger (numerator value)))
     :denominator (.toString (biginteger (denominator value)))}

    :else nil))

(def p15-s23-c6c10-deferred-ratio-descriptor-keys
  #{:artifact :kind :raw :numerator-spelling :denominator-spelling
    :numerator :denominator :semantic-validation :reason})

(defn p15-s23-c6c10-deferred-ratio-descriptor?
  [value]
  (and (map? value)
       (= p15-s23-c6c10-deferred-ratio-descriptor-keys
          (set (keys value)))
       (= :uniform/deferred-ratio-literal (:artifact value))
       (= :ratio (:kind value))
       (string? (:raw value))
       (string? (:numerator-spelling value))
       (string? (:denominator-spelling value))
       (integer? (:numerator value))
       (integer? (:denominator value))
       (zero? (:denominator value))
       (= :deferred (:semantic-validation value))
       (= :zero-denominator (:reason value))))

(declare p15-s23-c6c10-base-numeric-occurrences
         p15-s23-c6c10-form-numeric-occurrence-index
         c3-c2-reader-integrity-report
         c3-syntax-stream-reader-products-authentic?
         c3-syntax-capability-proof
         c3-artifact-id)