

(defn p15-s23-c6c10-digest-ref-shape?
  "Recognize only the reserved one-key request reference shape.  Maps that
  merely contain :digest-ref alongside another key remain ordinary semantic
  maps and are traversed normally."
  [value]
  (let [c (class value)]
    (if (or (identical? clojure.lang.PersistentArrayMap c)
            (identical? clojure.lang.PersistentHashMap c))
      (and (= 1 (count value))
           (contains? value :digest-ref))
      (and (map? value)
           (= #{:digest-ref} (set (keys value)))))))

(defn p15-s23-c6c10-exact-digest-ref-ordinal!
  [source-path value request-count consumer-ordinal]
  (when-not (p15-s23-c6c10-digest-ref-shape? value)
    (p15-s23-c6c10-host-fail!
     "C6-VERIFY" source-path :exact-one-key-digest-reference
     {:observed value}))
  (let [ordinal (:digest-ref value)]
    (when-not (and (integer? ordinal)
                   (<= 0 ordinal)
                   (< ordinal request-count)
                   (or (nil? consumer-ordinal)
                       (< ordinal consumer-ordinal)))
      (p15-s23-c6c10-host-fail!
       "C6-VERIFY" source-path :bounded-prior-digest-reference
       {:digest-ref ordinal
        :consumer-ordinal consumer-ordinal
        :request-count request-count}))
    ordinal))

(defn p15-s23-c6c10-collect-digest-ref-ordinals!
  [source-path value request-count consumer-ordinal]
  (letfn [(collect [item ordinals]
            (cond
              (p15-s23-c6c10-digest-ref-shape? item)
              (conj ordinals
                    (p15-s23-c6c10-exact-digest-ref-ordinal!
                     source-path item request-count consumer-ordinal))

              (map? item)
              (reduce (fn [result [key child]]
                        (collect child (collect key result)))
                      ordinals
                      item)

              (or (vector? item) (set? item) (list? item))
              (reduce (fn [result child]
                        (collect child result))
                      ordinals
                      item)

              :else ordinals))]
    (collect value [])))

(defn p15-s23-c6c10-canonical-identity
  [source-path value]
  (p15-s23-c6c10-canonical-form* source-path value))

(defn p15-s23-c6c10-unique-resolved-values!
  [source-path missing-fact values]
  ;; Validate the entire input before hashing or comparing any member, as the
  ;; original eager canonical-form pass did. No normalized trees are retained.
  (doseq [value values]
    (if (p15-s23-c6c10-streaming-scalar-value? value)
      (p15-s23-c6c10-streaming-validate-scalar! source-path value)
      (p15-s23-c6c10-streaming-validation! source-path value)))
  (let [scalar-only? (every? p15-s23-c6c10-streaming-scalar-value? values)
        ;; In this validated domain, host equality is exactly canonical
        ;; equality. Ratios, decimals and containers deliberately stay on the
        ;; typed canonical path. Ordinary source-map keys need no hash streams.
        canonical-count
        (if scalar-only?
          (count (distinct values))
          (loop [remaining (seq values) buckets {} total 0]
          (if-not remaining
            total
            (let [value (first remaining)
                  digest (p15-s23-c6c10-streaming-digest source-path value)
                  bucket (get buckets digest [])
                  ;; Digests select buckets only. Exact forms distinguish real
                  ;; hash collisions from duplicates, without retaining forms
                  ;; for every value in the surrounding map or set.
                  duplicate? (when (seq bucket)
                               (let [form (p15-s23-c6c10-canonical-identity source-path value)]
                                 (some #(= form (p15-s23-c6c10-canonical-identity source-path %)) bucket)))]
              (recur (next remaining)
                     (if duplicate? buckets (assoc buckets digest (conj bucket value)))
                     (if duplicate? total (inc total)))))))
        host-count (if scalar-only? canonical-count (count (distinct values)))]
    ;; Clojure would also merge host-equal but canonically distinct values
    ;; (for example a vector and a list) during map/set construction.
    (when-not (and (= (count values) canonical-count)
                   (= (count values) host-count))
      (p15-s23-c6c10-host-fail!
       "C6-VERIFY" source-path missing-fact
       {:value-count (count values)
        :canonical-identity-count canonical-count
        :host-equality-count host-count})))
  values)

(defn- p15-s23-c6c10-reuse-resolved-container [original rebuilt]
  ;; Recursion and collision checks have already completed. Keep the old
  ;; constructor's exact class, metadata removal and iteration order; compare
  ;; children by identity without invoking their equality/hash callbacks.
  (if (and (identical? (class original) (class rebuilt))
           (nil? (meta original))
           (= (count original) (count rebuilt))
           (if (map? rebuilt)
             (every? true? (map (fn [left right]
                                 (and (identical? (key left) (key right))
                                      (identical? (val left) (val right))))
                               original rebuilt))
             (every? true? (map identical? original rebuilt))))
    original rebuilt))

(defn p15-s23-c6c10-resolve-digest-references!
  [source-path value request-count consumer-ordinal resolved-digests]
  (when-not
   (and (vector? resolved-digests)
        (= (count resolved-digests)
           (if (nil? consumer-ordinal)
             request-count
             consumer-ordinal))
        (every? #(and (string? %)
                      (boolean (re-matches #"sha256:[0-9a-f]{64}" %)))
                resolved-digests))
    (p15-s23-c6c10-host-fail!
     "C6-VERIFY" source-path :exact-prior-resolved-digest-vector
     {:request-count request-count
      :consumer-ordinal consumer-ordinal
      :resolved-digest-count
      (when (vector? resolved-digests) (count resolved-digests))}))
  (letfn [(resolve-value [item]
            (cond
              (p15-s23-c6c10-digest-ref-shape? item)
              (let [ordinal
                    (p15-s23-c6c10-exact-digest-ref-ordinal!
                     source-path item request-count consumer-ordinal)
                    digest (get resolved-digests ordinal ::missing)]
                (when (= ::missing digest)
                  (p15-s23-c6c10-host-fail!
                   "C6-VERIFY" source-path :resolved-prior-digest-reference
                   {:digest-ref ordinal
                    :consumer-ordinal consumer-ordinal}))
                digest)

              (map? item)
              (if (and (nil? (meta item))
                       (or (identical? clojure.lang.PersistentArrayMap (class item))
                           (identical? clojure.lang.PersistentHashMap (class item))))
                (if (zero? (count item))
                  item
                  (let [keyword-keys?
                        (loop [^java.util.Iterator it (.iterator ^Iterable item)]
                          (if (.hasNext it)
                            (let [^java.util.Map$Entry e (.next it)]
                              (if (identical? clojure.lang.Keyword (class (.getKey e)))
                                (recur it)
                                false))
                            true))]
                    (if keyword-keys?
                      (let [updated
                            (loop [^java.util.Iterator it (.iterator ^Iterable item)
                                   acc nil]
                              (if (.hasNext it)
                                (let [^java.util.Map$Entry e (.next it)
                                      k (.getKey e)
                                      v (.getValue e)
                                      rc (resolve-value v)]
                                  (if (identical? v rc)
                                    (recur it acc)
                                    (recur it (assoc (or acc item) k rc))))
                                acc))]
                        (loop [^java.util.Iterator it (.iterator ^Iterable item)]
                          (when (.hasNext it)
                            (let [^java.util.Map$Entry e (.next it)]
                              (p15-s23-c6c10-streaming-validate-scalar! source-path (.getKey e))
                              (recur it))))
                        (or updated item))
                      (let [entries (transient [])
                            keys (transient [])
                            changed? (volatile! false)]
                        (doseq [[k child] item]
                          (let [rk (resolve-value k)
                                rc (resolve-value child)]
                            (when-not (and (identical? k rk) (identical? child rc))
                              (vreset! changed? true))
                            (conj! keys rk)
                            (conj! entries [rk rc])))
                        (p15-s23-c6c10-unique-resolved-values!
                         source-path :collision-free-resolved-map-keys (persistent! keys))
                        (if (and (not @changed?)
                                 (nil? (meta item))
                                 (or (identical? clojure.lang.PersistentArrayMap (class item))
                                     (identical? clojure.lang.PersistentHashMap (class item))))
                          item
                          (p15-s23-c6c10-reuse-resolved-container item (into {} (persistent! entries))))))))
                (let [entries (transient [])
                      keys (transient [])
                      changed? (volatile! false)]
                  (doseq [[k child] item]
                    (let [rk (resolve-value k)
                          rc (resolve-value child)]
                      (when-not (and (identical? k rk) (identical? child rc))
                        (vreset! changed? true))
                      (conj! keys rk)
                      (conj! entries [rk rc])))
                  (p15-s23-c6c10-unique-resolved-values!
                   source-path :collision-free-resolved-map-keys (persistent! keys))
                  (if (and (not @changed?)
                           (nil? (meta item))
                           (or (identical? clojure.lang.PersistentArrayMap (class item))
                               (identical? clojure.lang.PersistentHashMap (class item))))
                    item
                    (p15-s23-c6c10-reuse-resolved-container item (into {} (persistent! entries))))))

              (vector? item)
              (if (and (nil? (meta item))
                       (identical? clojure.lang.PersistentVector (class item)))
                (let [n (count item)]
                  (loop [i 0 rebuilt nil]
                    (if (= i n)
                      (if rebuilt (persistent! rebuilt) item)
                      (let [child (nth item i)
                            rc (resolve-value child)]
                        (if (or rebuilt (not (identical? child rc)))
                          (let [acc (or rebuilt
                                        (let [t (transient [])]
                                          (loop [j 0]
                                            (if (< j i)
                                              (do (conj! t (nth item j)) (recur (inc j)))
                                              t))))]
                            (recur (inc i) (conj! acc rc)))
                          (recur (inc i) nil))))))
                (let [rebuilt (transient [])
                      changed? (volatile! false)]
                  (doseq [child item]
                    (let [rc (resolve-value child)]
                      (when-not (identical? child rc)
                        (vreset! changed? true))
                      (conj! rebuilt rc)))
                  (let [out (persistent! rebuilt)]
                    (if (and (not @changed?)
                             (nil? (meta item))
                             (identical? clojure.lang.PersistentVector (class item)))
                      item
                      (p15-s23-c6c10-reuse-resolved-container item out)))))

              (set? item)
              (let [items (mapv resolve-value item)]
                (p15-s23-c6c10-unique-resolved-values!
                 source-path :collision-free-resolved-set-items items)
                (p15-s23-c6c10-reuse-resolved-container item (into #{} items)))

              (list? item)
              (p15-s23-c6c10-reuse-resolved-container item (apply list (map resolve-value item)))

              :else item))]
    (resolve-value value)))

(def p15-s23-c6c10-accepted-builder-result-keys
  #{:artifact-template :authority :diagnostics :digest-graph-root
    :digest-graph-roots :digest-requests :status})

(def p15-s23-c6c10-rejected-builder-result-keysets
  #{#{:artifact-template :containment :diagnostics :digest-graph-roots
      :digest-requests :fatal? :status}
    #{:artifact-template :containment :diagnostics :digest-graph-roots
      :digest-requests :fatal? :propagated-upstream? :status}})

(defn p15-s23-c6c10-validate-builder-result-canonical-carrier!
  [source-path raw-result]
  ;; Validate native classes and cycles before looking up any result fields.
  (p15-s23-c6c10-canonical-form* source-path raw-result)
  (let [requests (when (map? raw-result) (:digest-requests raw-result))]
    (when-not (and (map? raw-result) (vector? requests))
      (p15-s23-c6c10-host-fail!
       "C6-VERIFY" source-path :digest-request-vector
       {:request-count (when (vector? requests) (count requests))})))
  {:status :passed})

(defn p15-s23-c6c10-validate-builder-result-envelope!
  [source-path raw-result]
  ;; This establishes metadata-free canonical native carriers and rejects cycles before
  ;; any recursive graph traversal below.
  (p15-s23-c6c10-validate-builder-result-canonical-carrier!
   source-path raw-result)
  (let [status (:status raw-result)
        keyset (when (map? raw-result) (set (keys raw-result)))
        sub? (= :checked-i64-sub-v1 (get-in raw-result [:artifact-template :scope :family]))
        mul? (= :checked-i64-mul-v1 (get-in raw-result [:artifact-template :scope :family]))
        scalar-target (get-in raw-result [:artifact-template :source-target])]
    (when-not
     (and (map? raw-result)
          (contains? #{:accepted :rejected} status)
          (if (= :accepted status)
            (and (= p15-s23-c6c10-accepted-builder-result-keys keyset)
                 (map? (:artifact-template raw-result))
                 (vector? (:diagnostics raw-result))
                 (empty? (:diagnostics raw-result))
                 (or
                  (and (= {:semantic-owner :uniform-source
                           :host-role :generic-validation-hashing-and-instantiation
                           :scope :bounded-pure-c6-c10 :self-hosted? false}
                          (:authority raw-result))
                       (not (contains? #{:checked-i64-add-v1 :checked-i64-sub-v1 :checked-i64-mul-v1
                                        :compositional-scalar-functions-v1}
                              (get-in raw-result [:artifact-template :scope :family]))))
                  (and (= {:semantic-owner :uniform-source
                           :host-role :generic-validation-hashing-and-instantiation
                           :scope :compositional-scalar-c6-c10 :self-hosted? false}
                          (:authority raw-result))
                       (contains? #{:jvm :js-ts} scalar-target)
                       (= [:uniform/p15-s23-stage2-uniform-checked-core-artifact 1
                           (if (= :js-ts scalar-target)
                             :complete-for-compositional-scalar-hosted-safe-js-ts-slice
                             :complete-for-compositional-scalar-hosted-safe-jvm-slice) :hosted scalar-target]
                          ((juxt :kind :schema-version :status :profile :source-target)
                           (:artifact-template raw-result)))
                       (= {:artifact :uniform/c6-c10-checked-core-scope-contract
                           :family :compositional-scalar-functions-v1 :whole-language? false
                           :profiles [:hosted] :safety-modes [:safe] :source-targets [scalar-target]
                           :source-operations [:literal :local :parameter :let-binding :let :do
                                               :if :truthy :integer-add :call :function]
                           :scalar-types [:uniform/i64 :uniform/bool]
                           :call-graph :nonrecursive-first-order-fixed-arity
                           :ownership :persistent-immutable
                           :numeric-mode :checked :numeric-failure :error/numeric
                           :evaluation-order :left-to-right
                           :forbidden [:recursion :closure :import :mutation :collection
                                       :subtraction :multiplication :backend-specific-lowering]}
                          (get-in raw-result [:artifact-template :scope])))
                  (and (= {:semantic-owner :uniform-source
                           :host-role :generic-validation-hashing-and-instantiation
                           :scope (if mul? :bounded-checked-i64-mul-c6-c10
                                    (if sub? :bounded-checked-i64-sub-c6-c10 :bounded-checked-i64-add-c6-c10)) :self-hosted? false}
                          (:authority raw-result))
                       (= [:uniform/p15-s23-stage2-uniform-checked-core-artifact 1
                           (if mul? :complete-for-checked-i64-mul-hosted-safe-jvm-slice
                             (if sub? :complete-for-checked-i64-sub-hosted-safe-jvm-slice
                               :complete-for-checked-i64-add-hosted-safe-jvm-slice)) :hosted :jvm]
                          ((juxt :kind :schema-version :status :profile :source-target) (:artifact-template raw-result)))
                       (= {:artifact :uniform/c6-c10-checked-core-scope-contract
                           :family (if mul? :checked-i64-mul-v1 (if sub? :checked-i64-sub-v1 :checked-i64-add-v1))
                           :profiles [:hosted] :safety-modes [:safe] :source-targets [:jvm]
                           :source-operations [:parameter :local (if mul? :integer-mul (if sub? :integer-sub :integer-add)) :function]
                           :scalar-literals [] :intrinsic-effects #{:error/raise} :intrinsic-capabilities #{}
                           :ownership :persistent-immutable :safety :runtime-checked :whole-language? false}
                          (get-in raw-result [:artifact-template :scope])))))
            (and (contains?
                  p15-s23-c6c10-rejected-builder-result-keysets keyset)
                 (true? (:fatal? raw-result))
                 (nil? (:artifact-template raw-result))
                 (vector? (:diagnostics raw-result))
                 (not (empty? (:diagnostics raw-result)))
                 (map? (:containment raw-result)))))
     (p15-s23-c6c10-host-fail!
      "C6-VERIFY" source-path :exact-uniform-builder-result-envelope
      {:status status :keys keyset}))
    raw-result))

(defn p15-s23-c6c10-request-graph-reachable-ordinals
  [requests root-ordinals]
  (loop [pending (vec root-ordinals)
         reachable #{}]
    (if (empty? pending)
      reachable
      (let [ordinal (peek pending)
            pending (pop pending)]
        (if (contains? reachable ordinal)
          (recur pending reachable)
          (recur (into pending (:depends-on (get requests ordinal)))
                 (conj reachable ordinal)))))))
