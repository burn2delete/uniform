

(defn- c3-reader-integrity-call
  [operation & args]
  (if *c3-reader-integrity-leaf-call?*
    (apply operation args)
    (binding [*c3-reader-integrity-leaf-call?* true]
      (c3-reader-integrity/with-operations
       (c3-reader-integrity-ops)
       #(apply operation args)))))

(def ^:private c3-reader-integrity-report-cache (atom []))

(defn- c3-reader-integrity-ops-identical?
  [a b]
  (and (= (count a) (count b))
       (every? (fn [[k v]] (identical? v (get b k))) a)))

(defn- c3-reader-integrity-default-ops-active?
  [ops]
  (and (nil? clojure.core/*print-length*)
       (nil? clojure.core/*print-level*)
       (not clojure.core/*print-dup*)
       (nil? (.getThreadBinding #'c2-lexical-product-validation))
       (nil? (.getThreadBinding #'c2-incremental-hashes))
       (nil? (.getThreadBinding #'c2-literal-records))
       (nil? (.getThreadBinding #'c2-deferred-semantic-literals))
       (nil? (.getThreadBinding #'c2-reader-artifact-id))
       (identical? c2-lexical-product-validation (:c2-lexical-product-validation ops))
       (identical? c2-incremental-hashes (:c2-incremental-hashes ops))
       (identical? c2-literal-records (:c2-literal-records ops))
       (identical? c2-deferred-semantic-literals (:c2-deferred-semantic-literals ops))
       (identical? c2-reader-artifact-id (:c2-reader-artifact-id ops))))

(defn- c3-c2-reader-integrity-report-raw
  [c2-artifact]
  (if (or *c3-reader-integrity-leaf-call?* (not (map? c2-artifact)))
    (c3-reader-integrity-call
     c3-reader-integrity/c3-c2-reader-integrity-report c2-artifact)
    (let [ops (c3-reader-integrity-ops)
          cached (when (c3-reader-integrity-default-ops-active? ops)
                   (some (fn [[artifact-ref cached-ops report]]
                           (when (and (identical? (.get ^java.lang.ref.WeakReference artifact-ref)
                                                  c2-artifact)
                                      (c3-reader-integrity-ops-identical? cached-ops ops))
                             report))
                         @c3-reader-integrity-report-cache))]
      (or cached
          (let [report (c3-reader-integrity-call
                        c3-reader-integrity/c3-c2-reader-integrity-report c2-artifact)]
            (when (and (true? (:authentic? report))
                       (c3-reader-integrity-default-ops-active? ops))
              (swap! c3-reader-integrity-report-cache
                     (fn [entries]
                       (let [live (filterv (fn [[r _ _]] (some? (.get ^java.lang.ref.WeakReference r)))
                                           entries)
                             kept (if (>= (count live) 8)
                                    (subvec live (- (count live) 7))
                                    live)]
                         (conj kept [(java.lang.ref.WeakReference. c2-artifact) ops report])))))
            report)))))

(defn c3-c2-reader-integrity-report
  [c2-artifact]
  (let [full-c2-artifact (:full-c2-artifact c2-artifact)]
    (if-not (and (map? full-c2-artifact)
                 (map? (:reader-selection c2-artifact)))
      (c3-c2-reader-integrity-report-raw c2-artifact)
      (let [raw-report (c3-c2-reader-integrity-report-raw full-c2-artifact)
            source-path (get-in full-c2-artifact [:source-unit-record :path])
            selection (:reader-selection c2-artifact)
            selection-report
            (try
              (let [source-text (c2-reader-artifact-source-text
                                source-path full-c2-artifact)
                    with-fresh-receipts
                    (requiring-resolve
                     'uniform.reader.conditionals/with-fresh-receipts)
                    expected
                    (with-fresh-receipts
                     #(active-c2-reader-view
                       source-path source-text full-c2-artifact
                       (:descriptor selection)))
                    selected-fields
                    [:kind :artifact-id :reader-selection :unselected-products
                     :selected-products :form-tree :top-level-form-ids
                     :parsed-records :parsed-semantic-values
                     :syntax-seed-stream :reader-source-map
                     :source-overrides :module]]
                {:authentic?
                 (and (= (:artifact-id expected) (:artifact-id c2-artifact))
                      (= (select-keys expected selected-fields)
                         (select-keys c2-artifact selected-fields)))})
              (catch Exception ex
                {:authentic? false
                 :failure (select-keys (ex-data ex) [:id :stage])}))
            authentic? (and (:authentic? raw-report)
                            (:authentic? selection-report))]
        (assoc raw-report
               :reader-selection-authentic? (:authentic? selection-report)
               :reader-selection-failure (:failure selection-report)
               :authentic? (boolean authentic?)
               :failures (cond-> (:failures raw-report)
                           (not (:authentic? selection-report))
                           (conj :reader-selection-authentic?)))))))

(defn c3-validate-c2-reader-artifact!
  [source-path c2-artifact]
  (c3-reader-integrity-call
   c3-reader-integrity/c3-validate-c2-reader-artifact!
   source-path c2-artifact))

(declare c3-deferred-ratio-descriptor-from-raw
         c3-form-index c3-token-index
         c3-ratio-descriptor-from-raw
         c3-lossless-literal-descriptor
         c3-tagged-literal-descriptor
         c3-source-form-kind
         c3-source-facts)

(defn- c3-literal-projection-ops
  []
  {:c3-c2-reader-integrity-report c3-c2-reader-integrity-report
   :c3-form-index c3-form-index :c3-token-index c3-token-index
   :form-kind form-kind
   :c3-deferred-ratio-descriptor-from-raw
   c3-deferred-ratio-descriptor-from-raw
   :c3-ratio-descriptor-from-raw c3-ratio-descriptor-from-raw
   :c3-lossless-literal-descriptor c3-lossless-literal-descriptor
   :c3-tagged-literal-descriptor c3-tagged-literal-descriptor
   :c3-source-form-kind c3-source-form-kind
   :c3-source-facts c3-source-facts})
